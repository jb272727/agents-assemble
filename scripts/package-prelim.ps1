$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repositoryRoot
try {
    & .\mvnw.cmd -B -ntp clean package
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed; no deployment package was created.' }

    $bundleRoot = Join-Path $repositoryRoot 'target\mukki-prelim'
    $bundleConfig = Join-Path $bundleRoot 'conf\MukkiAgents'
    New-Item -ItemType Directory -Path $bundleConfig -Force | Out-Null
    Copy-Item -LiteralPath 'javaagents\target\javaagents-2022-1.1-jar-with-dependencies.jar' -Destination $bundleRoot
    Copy-Item -LiteralPath 'scripts\run-prelim.sh' -Destination (Join-Path $bundleRoot 'run.sh')
    Copy-Item -LiteralPath 'javaagents\conf\MukkiAgents\javaagentsconfig.json' -Destination $bundleConfig
    Copy-Item -LiteralPath 'javaagents\conf\MukkiAgents\eismassimconfig.json' -Destination $bundleConfig

    $archivePath = Join-Path $repositoryRoot 'target\mukki-prelim.zip'
    # jar creates portable ZIP paths and directory metadata for Linux unzip.
    & jar --create --file $archivePath --no-manifest -C (Join-Path $repositoryRoot 'target') mukki-prelim
    if ($LASTEXITCODE -ne 0) { throw 'Creating the deployment ZIP failed.' }
    Write-Output "Deployment package: $archivePath"
}
finally {
    Pop-Location
}
