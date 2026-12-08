param([switch]$SkipBuild, [switch]$FullMatch)

$ErrorActionPreference = 'Stop'
$repoDir = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoDir
try {
    if (-not $SkipBuild) {
        & .\mvnw.cmd package -q
        if ($LASTEXITCODE -ne 0) { throw 'Agent build failed.' }
    }
    $classpath = 'javaagents/target/test-classes;javaagents/target/javaagents-2022-1.1-jar-with-dependencies.jar;server/server-2022-1.1-jar-with-dependencies.jar'
    foreach ($testClass in @('massim.javaagents.agents.MukkiAgentTest', 'massim.javaagents.IndependentWorkerTest', 'massim.javaagents.agents.MapSyncManagerTest', 'massim.javaagents.agents.MapTeamTest', 'massim.javaagents.agents.MapTeamEngineTest', 'massim.javaagents.agents.AssemblyEngineTest', 'massim.javaagents.agents.TurtleAgentTest')) {
        & java -cp $classpath $testClass
        if ($LASTEXITCODE -ne 0) { throw "Strategy checks failed: $testClass" }
    }
    & java -cp $classpath massim.javaagents.agents.TurtleBankEngineTest
    if ($LASTEXITCODE -ne 0) { throw 'Turtle bank engine checks failed.' }
    & java -cp $classpath massim.javaagents.agents.PlanningBudgetTest
    if ($LASTEXITCODE -ne 0) { throw 'Planning work-budget checks failed.' }
    & java -cp $classpath massim.javaagents.SchedulerRosterTest
    if ($LASTEXITCODE -ne 0) { throw 'Automatic roster checks failed.' }
    & java -cp $classpath massim.javaagents.agents.LiveTurtlePolicyTest
    if ($LASTEXITCODE -ne 0) { throw 'Live turtle policy checks failed.' }
    if ($FullMatch) {
        & java -cp $classpath massim.javaagents.agents.MapTeamMatchTest
        if ($LASTEXITCODE -ne 0) { throw 'Ten-worker match checks failed.' }
    }
} finally {
    Pop-Location
}
