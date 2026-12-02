$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$serverRoot = Join-Path $repositoryRoot 'server'
$originalJar = Join-Path $serverRoot 'server-2022-1.1-jar-with-dependencies.jar'
$patchRoot = Join-Path $serverRoot 'target\manual-mode-fix'
$classesRoot = Join-Path $patchRoot 'classes'
$sourcePath = Join-Path $patchRoot 'Server.java'
$fixedJar = Join-Path $serverRoot 'target\server-2022-1.1-local-fixed.jar'

# The official release parses every team list with the outer loop index i.
# Using the team index j allows all entries in manual-mode to be scheduled.
$sourceUrl = 'https://raw.githubusercontent.com/agentcontest/massim_2022/a213453d493c618e6a575af85a34edea5a8e9d0e/server/src/main/java/massim/Server.java'
New-Item -ItemType Directory -Path $classesRoot -Force | Out-Null
Invoke-WebRequest -UseBasicParsing -Uri $sourceUrl -OutFile $sourcePath
$sourceText = [IO.File]::ReadAllText($sourcePath)
$originalLine = 'String team = teamList.optString(i, "");'
$fixedLine = 'String team = teamList.optString(j, "");'
if ([regex]::Matches($sourceText, [regex]::Escape($originalLine)).Count -ne 1) {
    throw 'The upstream source did not contain the expected manual-mode bug.'
}
[IO.File]::WriteAllText($sourcePath, $sourceText.Replace($originalLine, $fixedLine), (New-Object Text.UTF8Encoding($false)))

& javac --release 17 -classpath $originalJar -d $classesRoot $sourcePath
if ($LASTEXITCODE -ne 0) { throw 'Compiling the local server fix failed.' }

Copy-Item -LiteralPath $originalJar -Destination $fixedJar -Force
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open($fixedJar, [IO.Compression.ZipArchiveMode]::Update)
try {
    $entry = $archive.GetEntry('massim/Server.class')
    if ($null -eq $entry) { throw 'The server JAR did not contain massim/Server.class.' }
    $entry.Delete()
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $archive, (Join-Path $classesRoot 'massim\Server.class'), 'massim/Server.class'
    ) | Out-Null
}
finally {
    $archive.Dispose()
}
Write-Output "Local server with the manual schedule fix: $fixedJar"
