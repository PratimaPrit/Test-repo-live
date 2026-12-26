param(
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\17\bin',
    [string]$RabbitBin = 'C:\Program Files\RabbitMQ Server\rabbitmq_server-4.4.2\sbin'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$cache = Join-Path $root '.cache'
New-Item -ItemType Directory -Force -Path $cache | Out-Null
function Test-Port([int]$Port) {
    $client = [Net.Sockets.TcpClient]::new()
    try { return $client.ConnectAsync('127.0.0.1', $Port).Wait(500) -and $client.Connected }
    catch { return $false }
    finally { $client.Dispose() }
}
function Start-LocalProcess($Name, $Executable, $Arguments) {
    $process = Start-Process -FilePath $Executable -ArgumentList $Arguments -WorkingDirectory $root `
        -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $cache "$Name.log") `
        -RedirectStandardError (Join-Path $cache "$Name-error.log")
    Write-Output "Started $Name (PID $($process.Id))"
}
if (!(Test-Path (Join-Path $root '.env'))) { throw 'Run scripts/bootstrap.ps1 first.' }
foreach ($line in [IO.File]::ReadAllLines((Join-Path $root '.env'))) {
    if ($line -match '^([A-Z][A-Z0-9_]*)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2].Trim().Trim('"').Trim("'"), 'Process')
    }
}
foreach ($port in @(6379,5672)) {
    if (!(Test-Port $port)) { throw "Required local infrastructure is not running on port $port." }
}
if (!(Test-Port 55439)) {
    $data = Join-Path $root '.tools/testpg'
    if (!(Test-Path (Join-Path $data 'PG_VERSION'))) { throw 'The local PostgreSQL cluster .tools/testpg is missing.' }
    Start-LocalProcess 'local-postgres' (Join-Path $PostgresBin 'postgres.exe') @('-D',('"'+$data+'"'),'-p','55439','-h','127.0.0.1')
    for ($i=0; $i -lt 30 -and !(Test-Port 55439); $i++) { Start-Sleep -Milliseconds 500 }
}
$psql = Join-Path $PostgresBin 'psql.exe'
foreach ($service in @('identity','fulfillment','payment','support')) {
    $password = [Environment]::GetEnvironmentVariable($service.ToUpper()+'_DB_PASSWORD').Replace("'", "''")
    $sql = @"
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', '$service', '$password') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='$service') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', 'tomato_local_$service', '$service') WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname='tomato_local_$service') \gexec
"@
    $sql | & $psql -h 127.0.0.1 -p 55439 -U tomato_test -d postgres -w -v ON_ERROR_STOP=1 -q
    if ($LASTEXITCODE -ne 0) { throw "Database setup failed for $service." }
}
& (Join-Path $RabbitBin 'rabbitmqctl.bat') add_vhost tomato_local
if ($LASTEXITCODE -ne 0) { throw 'RabbitMQ vhost setup failed.' }
& (Join-Path $RabbitBin 'rabbitmqctl.bat') set_permissions -p tomato_local guest '.*' '.*' '.*'
if ($LASTEXITCODE -ne 0) { throw 'RabbitMQ permissions setup failed.' }
$env:REDIS_URL='redis://127.0.0.1:6379/15'
$env:RABBITMQ_HOST='127.0.0.1'
$env:RABBITMQ_PORT='5672'
$env:RABBITMQ_USER='guest'
$env:RABBITMQ_PASSWORD='guest'
$env:SPRING_RABBITMQ_VIRTUAL_HOST='tomato_local'
$env:ALLOWED_ORIGINS='http://localhost:8080,http://127.0.0.1:5173,http://localhost:5173'
$env:TRUSTED_PROXY_ADDRESSES='127.0.0.1,::1'
$env:ENABLE_EVAL_HOOKS='true'
$env:EVAL_ENABLED='true'
$env:PUBLIC_BASE_URL='http://localhost:8080'
$services = [ordered]@{identity=8081;fulfillment=8082;payment=8083;location=8084;tracking=8085;support=8086}
foreach ($entry in $services.GetEnumerator()) {
    [Environment]::SetEnvironmentVariable($entry.Key.ToUpper()+'_URL', 'http://127.0.0.1:'+$entry.Value, 'Process')
}
$java = (Get-Command java).Source
foreach ($name in @('identity','fulfillment','payment','location','tracking','support','dispatch-worker')) {
    $module = if ($name -eq 'dispatch-worker') {'fulfillment'} else {$name}
    $port = if ($name -eq 'dispatch-worker') {8182} else {$services[$name]}
    if (Test-Port $port) { Write-Output "$name already listening on $port"; continue }
    $jar = Join-Path $root "$module-service/target/$module-service-1.0.0.jar"
    if (!(Test-Path $jar)) { throw "Missing $jar. Build the backend with Maven first." }
    $env:PORT=[string]$port
    $env:WORKER_MODE=if ($name -eq 'dispatch-worker') {'true'} else {'false'}
    $env:DATABASE_URL="jdbc:postgresql://127.0.0.1:55439/tomato_local_$module"
    $env:DATABASE_USER=$module
    $env:DATABASE_PASSWORD=[Environment]::GetEnvironmentVariable($module.ToUpper()+'_DB_PASSWORD')
    Start-LocalProcess "local-$name" $java @('-Xms64m','-Xmx256m','-jar',('"'+$jar+'"'))
}
if (!(Test-Port 8080)) {
    Start-LocalProcess 'local-gateway' (Get-Command node).Source @(('"'+(Join-Path $root 'scripts/local-gateway.js')+'"'))
}
$pending = [Collections.Generic.List[int]]::new()
foreach ($port in @(8081,8082,8083,8084,8085,8086,8182,8080)) { $pending.Add($port) }
$deadline = [DateTime]::UtcNow.AddSeconds(150)
while ($pending.Count -gt 0 -and [DateTime]::UtcNow -lt $deadline) {
    foreach ($port in @($pending.ToArray())) {
        try {
            $health=Invoke-RestMethod "http://127.0.0.1:$port/actuator/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { Write-Output "Healthy: $port"; $pending.Remove($port) | Out-Null }
        } catch { }
    }
    if ($pending.Count -gt 0) { Start-Sleep -Seconds 2 }
}
if ($pending.Count -gt 0) { throw "Services not healthy on ports $pending. Inspect .cache/local-*-error.log and .cache/local-*.log." }
Write-Output 'Backend ready: http://127.0.0.1:8080. Open the UI at http://127.0.0.1:5173.'
