param(
    [ValidateSet('self', 'adaptive', 'mmd')][string[]]$Opponents = @('self', 'adaptive', 'mmd'),
    [long[]]$Seeds = @(17, 29, 43),
    [int[]]$Steps = @(400, 800),
    [ValidateSet('scarce', 'plentiful')][string[]]$Profiles = @('scarce', 'plentiful'),
    [ValidateRange(0, 2)][int[]]$Turtles = @(0, 1, 2),
    [ValidateSet('A', 'B')][string[]]$Sides = @('A', 'B'),
    [ValidateRange(1, 8)][int]$MaxParallel = 2,
    [string]$Output = 'javaagents/target/head-to-head/full',
    [switch]$SkipBuild,
    [switch]$PolicyStaffing,
    [ValidateRange(-1, 4)][int[]]$DynamicCaps = @(-1),
    [string]$PolicyFile = 'javaagents/conf/MukkiAgents/javaagentsconfig.json',
    [ValidateRange(10, 500)][int]$PlanningBudgetMs = 35,
    [ValidateRange(1, 5)][int]$Repeats = 1,
    [ValidateRange(-1, 100000)][int]$SearchNodesPerTurn = -1,
    [ValidateRange(1, 40)][int]$TeamSize = 10,
    [ValidateRange(0, 100)][int]$MapSize = 0,
    [ValidateRange(0, 4)][int]$MinTaskSize = 0,
    [ValidateRange(0, 4)][int]$MaxTaskSize = 0,
    [ValidateRange(0, 4)][int]$BlockTypes = 0,
    [ValidateRange(-1, 100)][int]$EventChance = -1,
    [ValidateRange(0, 800)][int]$SmokeSteps = 0,
    [switch]$Resume
)

$ErrorActionPreference = 'Stop'
$repoDir = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoDir
try {
    if ($Steps | Where-Object { $_ -le 0 }) { throw 'Steps must be positive.' }
    if (@($DynamicCaps | Where-Object { $_ -ge 0 }).Count -gt 0 -and (-not $PolicyStaffing -or @($Turtles | Where-Object { $_ -ne 0 }).Count -gt 0)) {
        throw 'Dynamic cap sweeps require -PolicyStaffing -Turtles 0.'
    }
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Agent build failed.' }
    }
    $python = Join-Path $repoDir 'javaagents/target/opponents/.venv/Scripts/python.exe'
    $mmd = Join-Path $repoDir 'javaagents/target/opponents/mapc2022-MMD'
    if ($Opponents -contains 'mmd') {
        # Pin the published competition submission. Do not alter its strategy.
        if (-not (Test-Path -LiteralPath $mmd)) {
            & git clone https://github.com/agentcontest/mapc2022-MMD.git $mmd
            if ($LASTEXITCODE -ne 0) { throw 'MMD clone failed.' }
        }
        $revision = & git -C $mmd rev-parse HEAD
        if ($revision -ne 'f46e9d5eda5abbe75f9da73834dda50f17044a01') { throw "Unexpected MMD revision: $revision" }
        if (-not (Test-Path -LiteralPath $python)) {
            & uv venv --python 3.10 (Split-Path -Parent (Split-Path -Parent $python))
            if ($LASTEXITCODE -ne 0) { throw 'Python environment setup failed.' }
        }
        # requests is the only runtime dependency imported with the GUI disabled.
        & uv pip install --python $python 'requests==2.27.1'
        if ($LASTEXITCODE -ne 0) { throw 'MMD dependency setup failed.' }
    }
    $outputDir = [IO.Path]::GetFullPath((Join-Path $repoDir $Output))
    New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
    $classpath = 'javaagents/target/test-classes;javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar;server/server-2022-1.1-jar-with-dependencies.jar'
    $queue = [Collections.Generic.Queue[object]]::new()
    foreach ($opponent in $Opponents) { foreach ($length in $Steps) { foreach ($profile in $Profiles) {
        foreach ($seed in $Seeds) { foreach ($side in $Sides) { foreach ($dynamicCap in $DynamicCaps) { foreach ($repeat in 1..$Repeats) { foreach ($count in $Turtles) {
            $name = "$opponent-$profile-seed$seed-steps$length-side$side-turtles$count"
            if ($dynamicCap -ge 0) { $name += "-cap$dynamicCap" }
            if ($Repeats -gt 1) { $name += "-repeat$repeat" }
            $matchDir = Join-Path $outputDir $name
            if ($Resume -and (Test-Path -LiteralPath (Join-Path $matchDir 'summary.json'))) { continue }
            New-Item -ItemType Directory -Path $matchDir -Force | Out-Null
            $queue.Enqueue(@{ Name = $name; Directory = $matchDir; Arguments = @(
                '-Xmx512m', '-XX:ActiveProcessorCount=2', "-Dbenchmark.dynamicCap=$dynamicCap", "-Dbenchmark.turtlePolicy=$PolicyFile",
                "-Dmukki.planningBudgetMillis=$PlanningBudgetMs", '-cp', $classpath, 'massim.javaagents.agents.HeadToHeadMatch',
                $opponent, "$count", $profile, "$seed", "$length", $side, $matchDir, "$PolicyStaffing".ToLowerInvariant()
            ) })
            if ($SearchNodesPerTurn -gt 0) {
                $queuedMatch = $queue.ToArray()[-1]
                $queuedMatch.Arguments = @("-Dmukki.searchNodesPerTurn=$SearchNodesPerTurn") + $queuedMatch.Arguments
            }
            $queuedMatch = $queue.ToArray()[-1]
            $extras = @("-Dbenchmark.teamSize=$TeamSize")
            if ($MapSize -gt 0) { $extras += "-Dbenchmark.mapSize=$MapSize" }
            if ($MinTaskSize -gt 0) { $extras += "-Dbenchmark.minTaskSize=$MinTaskSize" }
            if ($MaxTaskSize -gt 0) { $extras += "-Dbenchmark.maxTaskSize=$MaxTaskSize" }
            if ($BlockTypes -gt 0) { $extras += "-Dbenchmark.blockTypes=$BlockTypes" }
            if ($EventChance -ge 0) { $extras += "-Dbenchmark.eventChance=$EventChance" }
            if ($SmokeSteps -gt 0) { $extras += "-Dbenchmark.maxExecutedSteps=$SmokeSteps" }
            $queuedMatch.Arguments = $extras + $queuedMatch.Arguments
        } } } } }
    } } }
    $total = $queue.Count
    $manifestPath = Join-Path $outputDir 'manifest.json'
    if (-not $Resume -or -not (Test-Path -LiteralPath $manifestPath)) {
        $inputs = @('javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar',
            'server/server-2022-1.1-jar-with-dependencies.jar',
            'javaagents/conf/MukkiAgents/javaagentsconfig.json', 'javaagents/conf/MukkiAgents/eismassimconfig.json',
            'final_project_artifacts/cse431prelim.json',
            'javaagents/src/test/java/massim/javaagents/agents/HeadToHeadMatch.java',
            'javaagents/src/test/java/massim/javaagents/agents/AdaptiveScorer.java', 'scripts/run-mmd-opponent.py', $PolicyFile,
            'javaagents/src/main/java/massim/javaagents/agents/TurtlePolicy.java',
            'javaagents/src/main/java/massim/javaagents/agents/TurtleTeam.java',
            'javaagents/src/main/java/massim/javaagents/agents/AssemblyCoordinator.java',
            'javaagents/src/main/java/massim/javaagents/agents/AssemblyPlan.java',
            'javaagents/src/main/java/massim/javaagents/agents/LocalMap.java',
            'javaagents/src/main/java/massim/javaagents/agents/MapSyncManager.java',
            'javaagents/src/main/java/massim/javaagents/agents/StrategyDiagnostics.java',
            'javaagents/src/main/java/massim/javaagents/agents/MukkiAgent.java')
        @{
            date = (Get-Date -Format 'yyyy-MM-dd')
            agentsCommit = (& git rev-parse HEAD); worktreeStatus = @(& git status --short)
            mmdCommit = if ($Opponents -contains 'mmd') { $revision } else { $null }
            opponents = $Opponents; seeds = $Seeds; lengths = $Steps; profiles = $Profiles
            turtles = $Turtles; factionAssignments = $Sides; plannedMatches = $total; parallelMatches = $MaxParallel
            policyStaffing = [bool]$PolicyStaffing
            dynamicCaps = $DynamicCaps; policyFile = $PolicyFile; planningBudgetMs = $PlanningBudgetMs; repeats = $Repeats
            searchNodesPerTurn = $SearchNodesPerTurn
            teamSize = $TeamSize; mapSize = $MapSize; minTaskSize = $MinTaskSize; maxTaskSize = $MaxTaskSize
            blockTypes = $BlockTypes; eventChancePercent = $EventChance; smokeSteps = $SmokeSteps
            sourceAndBinaryHashes = @($inputs | ForEach-Object {
                @{ path = $_; sha256 = (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash }
            })
        } | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $manifestPath
    }
    $running = [Collections.Generic.List[object]]::new()
    $completed = 0
    $failures = [Collections.Generic.List[string]]::new()
    try {
        while ($queue.Count -gt 0 -or $running.Count -gt 0) {
            while ($queue.Count -gt 0 -and $running.Count -lt $MaxParallel) {
                $match = $queue.Dequeue()
                $quotedArgs = ($match.Arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
                $process = Start-Process -FilePath java -ArgumentList $quotedArgs -WorkingDirectory $repoDir -WindowStyle Hidden -PassThru `
                    -RedirectStandardOutput (Join-Path $match.Directory 'stdout.log') -RedirectStandardError (Join-Path $match.Directory 'stderr.log')
                $running.Add(@{ Process = $process; Match = $match })
            }
            Start-Sleep -Milliseconds 500
            foreach ($entry in @($running.ToArray())) {
                if (-not $entry.Process.HasExited) { continue }
                $completed++
                $summaryPath = Join-Path $entry.Match.Directory 'summary.json'
                if (-not (Test-Path -LiteralPath $summaryPath)) {
                    $failures.Add($entry.Match.Name)
                    Write-Output "[$completed/$total] FAILED $($entry.Match.Name): $(Get-Content (Join-Path $entry.Match.Directory 'stderr.log') -Raw)"
                } else {
                    $summary = Get-Content -LiteralPath $summaryPath -Raw | ConvertFrom-Json
                    Write-Output "[$completed/$total] $($entry.Match.Name): $($summary.ourScore)-$($summary.opponentScore), margin $($summary.margin), $([Math]::Round($summary.wallSeconds, 1))s"
                }
                [void]$running.Remove($entry)
            }
        }
    } finally {
        foreach ($entry in $running) {
            # Only terminate processes owned by this run, including their MMD child.
            & taskkill /PID $entry.Process.Id /T /F 2>$null | Out-Null
        }
    }
    if (Test-Path -LiteralPath $python) {
        if (@($DynamicCaps | Where-Object { $_ -ge 0 }).Count -gt 0) {
            & $python scripts/report-dynamic-tuning.py $outputDir
            if ($LASTEXITCODE -ne 0) { throw 'Dynamic-cap aggregation failed.' }
        } else {
        & $python scripts/summarize-head-to-head.py $outputDir
        if ($LASTEXITCODE -ne 0) { throw 'Benchmark aggregation failed.' }
        & $python scripts/report-head-to-head.py $outputDir
        if ($LASTEXITCODE -ne 0) { throw 'Benchmark report failed.' }
        }
    }
    if ($failures.Count -gt 0) { throw "$($failures.Count) matches failed; inspect their stderr.log and mmd.log." }
} finally { Pop-Location }
