param(
  [string]$AdminEmail = 'admin@tomato.local'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root '.env'
if (Test-Path -LiteralPath $envFile) { throw '.env already exists. Keep your current deployment secrets and edit it directly.' }
function New-Secret([int]$Count = 48) {
  $bytes = [byte[]]::new($Count)
  $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
  try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
  return [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','A').Replace('/','B')
}
$adminPassword = New-Secret 24
$values = [ordered]@{
  HTTP_PORT='8080'
  PUBLIC_BASE_URL='http://localhost:8080'
  ALLOWED_ORIGINS='http://localhost:8080'
  ENABLE_EVAL_HOOKS='true'
  EVAL_WEBHOOK_SECRET='whsec_aiopen_r2_test'
  POSTGRES_ADMIN_PASSWORD=(New-Secret)
  IDENTITY_DB_PASSWORD=(New-Secret)
  FULFILLMENT_DB_PASSWORD=(New-Secret)
  PAYMENT_DB_PASSWORD=(New-Secret)
  SUPPORT_DB_PASSWORD=(New-Secret)
  RABBITMQ_PASSWORD=(New-Secret)
  JWT_SECRET=(New-Secret)
  INTERNAL_JWT_SECRET=(New-Secret)
  BOOTSTRAP_ADMIN_EMAIL=$AdminEmail
  BOOTSTRAP_ADMIN_PASSWORD=$adminPassword
  CASHFREE_ENV='sandbox'
  CASHFREE_CLIENT_ID=''
  CASHFREE_CLIENT_SECRET=''
  CASHFREE_API_VERSION='2025-01-01'
  AI_PROVIDER='gemini'
  GEMINI_API_KEY=''
  GEMINI_MODEL='gemini-3.5-flash-lite'
  ANTHROPIC_API_KEY=''
  ANTHROPIC_MODEL=''
  AI_DAILY_TOKEN_BUDGET='100000'
}
$content = ($values.GetEnumerator() | ForEach-Object { '{0}={1}' -f $_.Key,$_.Value }) -join "`n"
[System.IO.File]::WriteAllText($envFile,$content,[System.Text.UTF8Encoding]::new($false))
Write-Output 'Created local .env with private random credentials.'
Write-Output ('Bootstrap administrator: ' + $AdminEmail)
Write-Output ('One-time initial password: ' + $adminPassword)
Write-Output 'Save the initial password securely. This local setup has evaluator hooks enabled and Cashfree sandbox mode selected.'
