param(
    [int]$Steps = 400,
    [int[]]$Sizes = @(3, 4),
    [long[]]$Seeds = @(17),
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$repoDir = Split-Path -Parent $PSScriptRoot
if ($Steps -le 0) { throw 'Steps must be positive.' }
if ($Sizes | Where-Object { $_ -lt 1 -or $_ -gt 8 }) { throw 'Task sizes must be between 1 and 8.' }
Push-Location -LiteralPath $repoDir
try {
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Agent build failed.' }
    }
    $classpath = 'javaagents/target/test-classes;javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar;server/server-2022-1.1-jar-with-dependencies.jar'
    foreach ($size in $Sizes) {
        foreach ($seed in $Seeds) {
            $outputDir = "javaagents/target/assembly-matches/size$size-seed$seed-steps$Steps"
            Write-Output "Running $Steps steps with only $size-block tasks, seed $seed."
            & java "-Dmap.tests.taskSize=$size" "-Dmap.tests.seed=$seed" "-Dmap.tests.output=$outputDir" -cp $classpath massim.javaagents.agents.MapTeamMatchTest $Steps
            if ($LASTEXITCODE -ne 0) { throw "Match checks failed for task size $size, seed $seed." }
            Write-Output "Results: $outputDir/summary.json"
        }
    }
} finally {
    Pop-Location
}
