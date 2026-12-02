# Define the folder paths (resolved to full paths for .NET ProcessStartInfo)
$serverDir = Resolve-Path ".\server"
$agentDir  = Resolve-Path ".\javaagents"
$logDir    = $PSScriptRoot

# 1. Configure and start the server with redirected Standard Input
$serverPsi = New-Object System.Diagnostics.ProcessStartInfo
$serverPsi.FileName = "java"
$serverPsi.Arguments = "-jar server-2022-1.1-jar-with-dependencies.jar -conf conf/cse431prelim.json --monitor 8000"
$serverPsi.WorkingDirectory = $serverDir
$serverPsi.UseShellExecute = $false
$serverPsi.RedirectStandardInput = $true
$serverPsi.RedirectStandardOutput = $true
$serverPsi.RedirectStandardError = $true

$serverProcess = [System.Diagnostics.Process]::Start($serverPsi)

# Stream server outputs asynchronously to log files so buffers never deadlock
$serverOutTask = [System.IO.File]::WriteAllTextAsync("$logDir\server_output.log", "") # Initialize files
$serverOutWriter = [System.IO.StreamWriter]::new("$logDir\server_output.log", $false)
$serverErrWriter = [System.IO.StreamWriter]::new("$logDir\server_error.log", $false)
$serverOutWriter.AutoFlush = $true
$serverErrWriter.AutoFlush = $true

$outJob = Register-ObjectEvent -InputObject $serverProcess -EventName OutputDataReceived -Action {
    if ($null -ne $EventArgs.Data) { $Event.MessageData.WriteLine($EventArgs.Data) }
} -MessageData $serverOutWriter

$errJob = Register-ObjectEvent -InputObject $serverProcess -EventName ErrorDataReceived -Action {
    if ($null -ne $EventArgs.Data) { $Event.MessageData.WriteLine($EventArgs.Data) }
} -MessageData $serverErrWriter

$serverProcess.BeginOutputReadLine()
$serverProcess.BeginErrorReadLine()

Write-Output "Started server (PID: $($serverProcess.Id)). Waiting 3 seconds for initialization..."
Start-Sleep -Seconds 3

# 2. Start the agent from its own directory
$agentArgs = "-jar", "target/javaagents-2022-1.1-jar-with-dependencies.jar", "conf/MukkiPrelimLocal"
$agentProcess = Start-Process -FilePath "java" `
    -ArgumentList $agentArgs `
    -WorkingDirectory $agentDir `
    -RedirectStandardOutput "$logDir\agent_output.log" `
    -RedirectStandardError "$logDir\agent_error.log" `
    -PassThru

Write-Output "Started agent (PID: $($agentProcess.Id)). Waiting for agent to connect..."

# 3. Wait for the agent to connect, then simulate pressing Enter on the server
Start-Sleep -Seconds 3
$serverProcess.StandardInput.WriteLine("")
Write-Output "Sent Enter keystroke to server."

# Optional: Wait for the simulation to finish and clean up file handles
$agentProcess.WaitForExit()
Write-Output "Agent finished. Closing log streams..."

Unregister-Event -SourceIdentifier $outJob.Name
Unregister-Event -SourceIdentifier $errJob.Name
$serverOutWriter.Close()
$serverErrWriter.Close()
