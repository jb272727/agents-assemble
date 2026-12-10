<#
.SYNOPSIS
Build and watch one local MukkiAgents-versus-MukkiAgents game.
.EXAMPLE
.\runSelfPlay.ps1 -Game 1
.EXAMPLE
.\runSelfPlay.ps1 -Game 3 -SkipBuild
.EXAMPLE
.\runSelfPlay.ps1 -Game 2 -Steps 10 -AutoStart -NoBrowser
#>
[CmdletBinding()]
param(
    [ValidateRange(1, 3)][int]$Game = 1,
    [Nullable[long]]$Seed,
    [ValidateRange(0, 800)][int]$Steps = 0,
    [ValidateRange(1024, 65535)][int]$Port = 12300,
    [ValidateRange(1024, 65535)][int]$MonitorPort = 8000,
    [switch]$SkipBuild,
    [switch]$NoBrowser,
    [switch]$AutoStart,
    [switch]$PrepareOnly
)

$ErrorActionPreference = 'Stop'
$repoDir = $PSScriptRoot
$utf8 = New-Object Text.UTF8Encoding($false)
$children = [Collections.Generic.List[object]]::new()

function Write-JsonFile($Value, [string]$Path) {
    [IO.File]::WriteAllText($Path, ($Value | ConvertTo-Json -Depth 50), $utf8)
}

function Read-SharedLog([string]$Path) {
    $stream = [IO.File]::Open($Path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
    $reader = [IO.StreamReader]::new($stream)
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}

function Assert-PortAvailable([int]$Number) {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Any, $Number)
    try { $listener.Start() }
    catch { throw "Port $Number is already in use. Close the previous game or select -Port and -MonitorPort." }
    finally { $listener.Stop() }
}

function Start-JavaProcess([string]$Name, [string[]]$JavaArguments, [string]$WorkingDirectory) {
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = (Get-Command java -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    # These arguments are fixed flags, numbers and Windows paths (no embedded quotes).
    $info.Arguments = ($JavaArguments | ForEach-Object { '"{0}"' -f $_ }) -join ' '
    $info.WorkingDirectory = $WorkingDirectory
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.WindowStyle = 'Hidden'
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $child = [pscustomobject]@{
        Name = $Name
        Process = [Diagnostics.Process]::new()
        Started = $false
        OutLog = Join-Path $runDir "$Name.stdout.log"
        ErrLog = Join-Path $runDir "$Name.stderr.log"
        Streams = @()
        Copies = @()
    }
    $children.Add($child)
    $child.Process.StartInfo = $info
    foreach ($suffix in @('stdout', 'stderr')) {
        # Buffer size 1 keeps readiness messages visible while Java is still running.
        $child.Streams += [IO.FileStream]::new((Join-Path $runDir "$Name.$suffix.log"),
            [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::ReadWrite, 1, [IO.FileOptions]::Asynchronous)
    }
    $child.Started = $child.Process.Start()
    $child.Copies = @(
        $child.Process.StandardOutput.BaseStream.CopyToAsync($child.Streams[0]),
        $child.Process.StandardError.BaseStream.CopyToAsync($child.Streams[1])
    )
    return $child
}

function Wait-ForMatchCondition([scriptblock]$Condition, [string]$Description, [int]$Seconds = 90) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    while (-not (& $Condition)) {
        foreach ($child in $children) {
            if ($child.Started -and $child.Process.HasExited) {
                throw "$($child.Name) exited while $Description. See logs in $runDir"
            }
            if ($child.Started -and (Read-SharedLog $child.ErrLog) -match '(?m)^(Exception in thread|org\.json\.JSONException:)') {
                throw "$($child.Name) reported a Java exception while $Description. See $($child.ErrLog)"
            }
        }
        if ($timer.Elapsed.TotalSeconds -gt $Seconds) {
            throw "Timed out while $Description. See logs in $runDir"
        }
        Start-Sleep -Milliseconds 250
    }
}

if ($Port -eq $MonitorPort) { throw 'The agent port and monitor port must differ.' }
$presets = Get-Content -LiteralPath (Join-Path $repoDir 'server/conf/MukkiSelfPlayPresets.json') -Raw | ConvertFrom-Json
$preset = $presets | Where-Object { $_.game -eq $Game }
if ($null -ne $Seed) { $preset.seed = $Seed }
if ($Steps -gt 0) { $preset.steps = $Steps }

# Generate fresh local copies from the authoritative live profile on every run.
$profileDir = Join-Path $repoDir 'javaagents/conf/MukkiAgents'
$agentTemplate = Get-Content -LiteralPath (Join-Path $profileDir 'javaagentsconfig.json') -Raw
$connectionTemplate = Get-Content -LiteralPath (Join-Path $profileDir 'eismassimconfig.json') -Raw
$primary = $agentTemplate | ConvertFrom-Json
$connections = $connectionTemplate | ConvertFrom-Json
if (@($primary.agents).Count -ne 1 -or @($connections.'multi-entities').Count -ne 1 -or @($connections.entities).Count -ne 0) {
    throw 'Self-play expects one automatic agent block and one multi-entity block in MukkiAgents.'
}
if ($primary.agents[0].count -ne -1 -or $connections.'multi-entities'[0].count -ne -1) {
    throw 'Self-play expects count: -1 in both authoritative MukkiAgents files.'
}
$teamNames = @($primary.agents[0].team, 'Mirror')
if ($teamNames[0] -eq $teamNames[1]) { throw 'The primary team must have a different name from Mirror.' }
$runName = 'game{0}-{1}' -f $Game, (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
$runDir = Join-Path $repoDir "javaagents/target/self-play/$runName"
New-Item -ItemType Directory -Path $runDir -Force | Out-Null
$teams = [ordered]@{}
$localProfiles = @()
foreach ($teamName in $teamNames) {
    $agent = $agentTemplate | ConvertFrom-Json
    $connection = $connectionTemplate | ConvertFrom-Json
    $block = $agent.agents[0]
    $entity = $connection.'multi-entities'[0]
    $block.team = $teamName
    $block.'agent-prefix' = $teamName
    $block.'entity-prefix' = "connection$teamName"
    $block.'start-index' = 1
    $entity.'name-prefix' = $block.'entity-prefix'
    $entity.'username-prefix' = "agent$teamName"
    $entity.'start-index' = 1
    $entity.password = 'selfplay'
    $connection.host = 'localhost'
    $connection.port = $Port
    $localDir = Join-Path $runDir $teamName
    New-Item -ItemType Directory -Path $localDir -Force | Out-Null
    Write-JsonFile $agent (Join-Path $localDir 'javaagentsconfig.json')
    Write-JsonFile $connection (Join-Path $localDir 'eismassimconfig.json')
    $localProfiles += $localDir
    $teams[$teamName] = @{ prefix = 'agent'; password = 'selfplay' }
}

# Keep preliminary terrain, roles, task durations, norms and dispenser supply as
# practice assumptions; only the email's announced variables change by preset.
$server = Get-Content -LiteralPath (Join-Path $repoDir 'server/conf/cse431prelim.json') -Raw | ConvertFrom-Json
$server.server.tournamentMode = 'round-robin'
$server.server.teamsPerMatch = 2
$server.server.launch = 'key'
$server.server.port = $Port
$server.server.waitBetweenSimulations = 0
$server.server.resultPath = Join-Path $runDir 'results'
$server.server.logPath = Join-Path $runDir 'logs'
$server.server.replayPath = Join-Path $runDir 'replays'
$server.PSObject.Properties.Remove('manual-mode')
$server.teams = $teams
$sim = $server.match[0]
$sim.steps = $preset.steps
$sim.randomSeed = $preset.seed
$sim.entities.standard = $preset.teamSize
$sim.grid.width = $preset.mapSize
$sim.grid.height = $preset.mapSize
$sim.tasks.size = $preset.taskSize
$sim.blockTypes = @($preset.blockTypes, $preset.blockTypes)
$sim.events.chance = $preset.eventChance
# Inline includes so the generated config is independent of its output location.
$roles = Get-Content -LiteralPath (Join-Path $repoDir 'server/conf/sim/roles/standard.json') -Raw | ConvertFrom-Json
$sim.roles = @($roles | ForEach-Object { $_ })
$sim.regulation = Get-Content -LiteralPath (Join-Path $repoDir 'server/conf/sim/norms/standard.json') -Raw | ConvertFrom-Json
$serverConfig = Join-Path $runDir 'server.json'
Write-JsonFile $server $serverConfig
Write-JsonFile $preset (Join-Path $runDir 'preset.json')
Write-Host "Game ${Game}: $($preset.name) -- $($preset.teamSize) vs $($preset.teamSize), $($preset.mapSize)x$($preset.mapSize), $($preset.steps) steps"
Write-Host "Tasks $($preset.taskSize -join '-'), $($preset.blockTypes) block types, $($preset.eventChance)% events, seed $($preset.seed)"
Write-Host "Configs, logs, results and replays: $runDir"
if ($PrepareOnly) { return }

Assert-PortAvailable $Port
Assert-PortAvailable $MonitorPort
Push-Location -LiteralPath $repoDir
try {
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Agent build failed.' }
    }
    $agentJar = Join-Path $repoDir 'javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar'
    $serverJar = Join-Path $repoDir 'server/server-2022-1.1-jar-with-dependencies.jar'
    foreach ($jar in @($agentJar, $serverJar)) {
        if (-not (Test-Path -LiteralPath $jar)) { throw "Missing JAR: $jar. Run without -SkipBuild to build the agents." }
    }
    $serverProcess = Start-JavaProcess 'server' @('-Xmx1g', '-jar', $serverJar, '-conf', $serverConfig, '--monitor', "$MonitorPort") (Join-Path $repoDir 'server')
    Write-Host 'Waiting for the local server and browser monitor...'
    Wait-ForMatchCondition { (Read-SharedLog $serverProcess.OutLog) -match 'Please press ENTER' } 'starting the server'
    $monitorUrl = "http://localhost:$MonitorPort/"
    Wait-ForMatchCondition {
        try { (Invoke-WebRequest -UseBasicParsing -Uri $monitorUrl -TimeoutSec 2).StatusCode -eq 200 }
        catch { $false }
    } 'starting the monitor'
    $agentProcesses = @()
    for ($index = 0; $index -lt $teamNames.Count; $index++) {
        # Separate JVMs keep both teams' scheduler, mailbox and static state isolated.
        $agentProcesses += Start-JavaProcess $teamNames[$index] @('-Xmx1g', '-jar', $agentJar, $localProfiles[$index]) (Join-Path $repoDir 'javaagents')
    }
    Write-Host "Waiting for all $($preset.teamSize * 2) agents to authenticate..."
    Wait-ForMatchCondition {
        $ready = $true
        foreach ($agentProcess in $agentProcesses) {
            $log = Read-SharedLog $agentProcess.OutLog
            if ([regex]::Matches($log, 'connection successfully authenticated').Count -ne $preset.teamSize -or $log -notmatch 'PHASE 4: RUNNING') {
                $ready = $false
            }
        }
        $ready
    } 'connecting both teams'
    Write-Host "Both teams ready. Watch at $monitorUrl"
    if (-not $NoBrowser) { Start-Process $monitorUrl }
    if (-not $AutoStart) { [void](Read-Host 'Press Enter when your browser is ready to start this game') }
    $serverProcess.Process.StandardInput.WriteLine('')
    $serverProcess.Process.StandardInput.Flush()
    Write-Host 'Game running. Ctrl+C stops the game and its three Java processes.'
    Wait-ForMatchCondition {
        (Read-SharedLog $serverProcess.OutLog) -match 'All simulations run - server ending now'
    } 'running the game' ([int]($preset.steps * $server.server.agentTimeout / 1000 + 120))
    $resultFile = Get-ChildItem -LiteralPath $server.server.resultPath -Filter '*.json' | Select-Object -First 1
    if ($null -eq $resultFile) { throw "The server finished without a result file. See $runDir" }
    $result = Get-Content -LiteralPath $resultFile.FullName -Raw | ConvertFrom-Json
    foreach ($simulation in $result.PSObject.Properties) {
        foreach ($team in $simulation.Value.PSObject.Properties) {
            Write-Host "$($team.Name): $($team.Value.score) points"
        }
    }
    Write-Host "Game finished. Saved results and replays: $runDir"
    if (-not $AutoStart) { [void](Read-Host 'Press Enter to close the monitor and release the ports') }
}
finally {
    # Stop only the processes owned by this invocation, including on Ctrl+C/failure.
    foreach ($child in $children) {
        if ($child.Started -and -not $child.Process.HasExited) {
            # Oracle's PATH shim can spawn the actual JVM as a child process.
            # .NET Framework's Kill() only stops the shim, leaving pipes/ports open.
            $stopInfo = [Diagnostics.ProcessStartInfo]::new()
            $stopInfo.FileName = Join-Path $env:SystemRoot 'System32/taskkill.exe'
            $stopInfo.Arguments = "/PID $($child.Process.Id) /T /F"
            $stopInfo.UseShellExecute = $false
            $stopInfo.CreateNoWindow = $true
            $stopInfo.RedirectStandardOutput = $true
            $stopInfo.RedirectStandardError = $true
            $stopProcess = [Diagnostics.Process]::Start($stopInfo)
            [void]$stopProcess.StandardOutput.ReadToEnd()
            [void]$stopProcess.StandardError.ReadToEnd()
            $stopProcess.WaitForExit()
            $stopProcess.Dispose()
            [void]$child.Process.WaitForExit(5000)
        }
        foreach ($copy in $child.Copies) {
            try { [void]$copy.GetAwaiter().GetResult() } catch { Write-Warning "Could not finish copying $($child.Name)'s log: $_" }
        }
        foreach ($stream in $child.Streams) { $stream.Dispose() }
        $child.Process.Dispose()
    }
    Pop-Location
}
