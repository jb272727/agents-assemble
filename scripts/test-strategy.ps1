param([switch]$SkipBuild)

$ErrorActionPreference = 'Stop'
$repoDir = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoDir
try {
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Agent build failed.' }
    }
    $classpath = 'javaagents/target/test-classes;javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar'
    foreach ($testClass in @('massim.javaagents.agents.MukkiAgentTest', 'massim.javaagents.IndependentWorkerTest', 'massim.javaagents.agents.MapSyncManagerTest')) {
        & java -cp $classpath $testClass
        if ($LASTEXITCODE -ne 0) { throw "Strategy checks failed: $testClass" }
    }
} finally {
    Pop-Location
}
