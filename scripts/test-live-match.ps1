param(
    [switch]$SkipBuild,
    [ValidateRange(20, 800)][int]$SmokeSteps = 120,
    [switch]$FullLength,
    [string]$Output = 'javaagents/target/live-match-smoke'
)
$ErrorActionPreference = 'Stop'
$repoDir = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoDir
try {
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
    }
    $cases = @(
        @{ Name='small-solo'; Team=10; Map=50; Steps=400; Min=1; Max=3; Types=2; Events=5; Seed=29 },
        @{ Name='small-assembly'; Team=10; Map=50; Steps=400; Min=2; Max=4; Types=4; Events=20; Seed=43 },
        @{ Name='large-mixed'; Team=40; Map=100; Steps=800; Min=1; Max=4; Types=4; Events=5; Seed=71 },
        @{ Name='large-assembly'; Team=40; Map=100; Steps=800; Min=2; Max=4; Types=2; Events=20; Seed=97 }
    )
    $audits = @()
    foreach ($case in $cases) {
        $caseOutput = Join-Path $Output $case.Name
        & .\scripts\test-head-to-head.ps1 -SkipBuild -PolicyStaffing -Turtles 0 -DynamicCaps 0,4 `
            -PolicyFile javaagents/conf/MukkiAgents/javaagentsconfig.json -SearchNodesPerTurn 12000 `
            -Opponents self -Seeds $case.Seed -Steps $case.Steps -Profiles plentiful -Sides A -MaxParallel 2 `
            -TeamSize $case.Team -MapSize $case.Map -MinTaskSize $case.Min -MaxTaskSize $case.Max `
            -BlockTypes $case.Types -EventChance $case.Events -SmokeSteps $(if ($FullLength) { 0 } else { $SmokeSteps }) -Output $caseOutput
        if ($LASTEXITCODE -ne 0) { throw "Live match case failed: $($case.Name)" }
        $caseAudit = Get-Content -LiteralPath (Join-Path $caseOutput 'validation.json') -Raw | ConvertFrom-Json
        if (-not $caseAudit.passed -or -not $caseAudit.complete) { throw "Incomplete or invalid case: $($case.Name)" }
        $ourRuns = @(Get-ChildItem -LiteralPath $caseOutput -Filter summary.json -Recurse | ForEach-Object {
            Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json
        })
        foreach ($run in $ourRuns) {
            if ($run.metrics.maxActiveTurtles -gt [Math]::Floor($case.Team / 10)) { throw 'Live staffing ceiling exceeded.' }
            foreach ($entry in $run.liveMatchProfiles) {
                if ($entry.profile.teamSize -ne $case.Team -or $entry.profile.totalSteps -ne $case.Steps) {
                    throw "Live profile did not read the actual initial percept: $($entry.agent)"
                }
            }
        }
        $audits += @{ case=$case.Name; passed=$true; conditions=$case; validation=$caseAudit }
    }
    @{ passed=$true; fullLength=[bool]$FullLength; smokeSteps=$SmokeSteps; cases=$audits } |
        ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $Output 'validation.json')
    Write-Output 'Live match matrix passed. Smoke runs check integration; they do not establish score superiority.'
} finally { Pop-Location }
