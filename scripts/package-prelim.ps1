param(
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9_-]*$')]
    [string]$PackageName = 'mukki-prelim'
)

$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repositoryRoot
try {
    & .\mvnw.cmd -B -ntp clean package
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed; no deployment package was created.' }

    # A fresh staging directory prevents removed/renamed source from an older
    # package leaking into the new archive.
    $stagingRoot = Join-Path $repositoryRoot ('target\packages\' + [guid]::NewGuid().ToString('N'))
    $bundleRoot = Join-Path $stagingRoot $PackageName
    New-Item -ItemType Directory -Path $bundleRoot -Force | Out-Null
    foreach ($file in @('pom.xml', 'mvnw', 'mvnw.cmd', 'runMukki.sh', 'README.md', 'COPYING.txt')) {
        Copy-Item -LiteralPath $file -Destination $bundleRoot
    }
    Copy-Item -LiteralPath '.mvn', 'docs' -Destination $bundleRoot -Recurse
    foreach ($module in @('protocol', 'eismassim', 'javaagents')) {
        $moduleRoot = Join-Path $bundleRoot $module
        New-Item -ItemType Directory -Path $moduleRoot -Force | Out-Null
        Copy-Item -LiteralPath "$module\pom.xml", "$module\src" -Destination $moduleRoot -Recurse
    }
    Copy-Item -LiteralPath 'javaagents\conf' -Destination (Join-Path $bundleRoot 'javaagents') -Recurse
    $bundleTarget = Join-Path $bundleRoot 'javaagents\target'
    New-Item -ItemType Directory -Path $bundleTarget -Force | Out-Null
    Copy-Item -LiteralPath 'javaagents\target\javaagents-2022-1.1-jar-with-dependencies.jar' -Destination $bundleTarget
    Copy-Item -LiteralPath 'scripts\run-prelim.sh' -Destination (Join-Path $bundleRoot 'run.sh')

    # Keep shell scripts usable even when this checkout has Windows line endings.
    $utf8 = [System.Text.UTF8Encoding]::new($false)
    foreach ($file in @('mvnw', 'runMukki.sh', 'run.sh')) {
        $path = Join-Path $bundleRoot $file
        $content = [System.IO.File]::ReadAllText($path).Replace("`r`n", "`n")
        [System.IO.File]::WriteAllText($path, $content, $utf8)
    }

    $archivePath = Join-Path $repositoryRoot "target\$PackageName.zip"
    # jar creates portable ZIP paths and directory metadata for Linux unzip.
    & jar --create --file $archivePath --no-manifest -C $stagingRoot $PackageName
    if ($LASTEXITCODE -ne 0) { throw 'Creating the deployment ZIP failed.' }
    Write-Output "Deployment package: $archivePath"
    Write-Output "On Debian: unzip $PackageName.zip, cd $PackageName, then sh runMukki.sh --skip-build"
    Write-Output 'To rebuild on Debian instead: sh runMukki.sh'
}
finally {
    Pop-Location
}
