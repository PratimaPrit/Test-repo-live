$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path $root 'frontend'
$cache = Join-Path $root '.cache'
New-Item -ItemType Directory -Force -Path $cache | Out-Null

try {
    $response = Invoke-WebRequest 'http://127.0.0.1:5173' -UseBasicParsing -TimeoutSec 2
    if ($response.StatusCode -eq 200) {
        Write-Output 'A server is already running at http://127.0.0.1:5173'
        return
    }
} catch { }

Push-Location $frontend
try {
    & npm.cmd ci --cache (Join-Path $cache 'npm') --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
    & npm.cmd run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
    # Preview serves the built React app without the development dependency scan.
    $process = Start-Process -FilePath (Get-Command node).Source `
        -ArgumentList 'node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','5173','--strictPort','--configLoader','native' `
        -WorkingDirectory $frontend -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $cache 'frontend.log') `
        -RedirectStandardError (Join-Path $cache 'frontend-error.log')
    for ($attempt = 0; $attempt -lt 30; $attempt++) {
        $process.Refresh()
        if ($process.HasExited) { throw 'UI server exited. Check .cache/frontend-error.log.' }
        try {
            $response = Invoke-WebRequest 'http://127.0.0.1:5173' -UseBasicParsing -TimeoutSec 2
            if ($response.StatusCode -eq 200) {
                Write-Output 'UI ready: http://127.0.0.1:5173'
                Write-Output 'Order, payment, and support actions require the backend on port 8080.'
                return
            }
        } catch { }
        Start-Sleep -Milliseconds 500
    }
    throw 'UI did not become ready. Check .cache/frontend-error.log.'
} finally {
    Pop-Location
}
