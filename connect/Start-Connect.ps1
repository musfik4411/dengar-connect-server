$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if (!(Test-Path .build/cloudflared.exe)) { throw 'Place the official cloudflared.exe in .build first.' }
if (!(Get-Command node -ErrorAction SilentlyContinue)) { throw 'Node.js required.' }
$start = [DateTime]::UtcNow
$server = Start-Process -FilePath (Get-Command node).Source -ArgumentList 'connect/server.mjs','--start' -PassThru -WindowStyle Hidden
try {
    for ($i=0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 1
        if ($server.HasExited) { throw 'Server stopped. Check port 47831 and internet access.' }
        if ((Test-Path .build/connect-host.txt) -and (Get-Item .build/connect-host.txt).LastWriteTimeUtc -ge $start) { break }
    }
    if ($i -ge 60) { throw 'No tunnel address received.' }
    Write-Host 'Dengar Connect is running. Keep this PC awake. Pair the phone using the private .build/connect-host.txt value. Never share that value with a guest.'
    Write-Host 'Use Connect > PC link settings on the phone. Send guests only the Share link invitation.'
    Read-Host 'Press Enter to stop the server and tunnel (automatic stop after four hours)'
} finally {
    if (!$server.HasExited) {
        Get-CimInstance Win32_Process -Filter "ParentProcessId=$($server.Id) AND Name='cloudflared.exe'" |
            ForEach-Object { Stop-Process -Id $_.ProcessId -ErrorAction SilentlyContinue }
        if (!$server.HasExited) { $server.Kill() }
    }
}
