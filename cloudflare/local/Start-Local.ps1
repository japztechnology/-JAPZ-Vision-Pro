$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (!(Get-Command node -ErrorAction SilentlyContinue)) { throw 'Install Node.js 22 LTS or later first.' }
if (!(Test-Path '../node_modules/.bin/wrangler.cmd')) {
  Push-Location ..
  try { npm.cmd install --no-save --package-lock=false wrangler; if ($LASTEXITCODE -ne 0) { throw 'Initial Wrangler installation failed. Connect to internet once.' } }
  finally { Pop-Location }
}
$wrangler = (Resolve-Path '../node_modules/.bin/wrangler.cmd').Path
$state = Join-Path $PSScriptRoot '.data'
New-Item -ItemType Directory -Path $state -Force | Out-Null
$pepperFile = Join-Path $state 'pepper.txt'
if (!(Test-Path $pepperFile)) {
  $bytes = New-Object byte[] 32
  $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
  try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
  [IO.File]::WriteAllText($pepperFile, ([BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant()))
}
$pepper = (Get-Content $pepperFile -Raw).Trim()
$cred = Get-Credential -Message 'Enter your EXISTING JAPZ Master email and password. These credentials stay on this PC.'
if (!$cred) { throw 'Master credentials required.' }
$password = $cred.GetNetworkCredential().Password
if ($password.Length -lt 12 -or $password.Length -gt 128 -or $cred.UserName -notmatch '^[^\s@]+@[^\s@]+\.[^\s@]+$') { throw 'Use your existing Master email and 12-128 character password.' }
function B64([string]$value) { [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($value)) }
$vars = Join-Path $PSScriptRoot '.dev.vars'
if (Test-Path $vars) { throw 'A local .dev.vars file already exists. Stop any existing local server first, then remove that temporary file.' }
try {
  $lines = @("LOCAL_MASTER_EMAIL_B64=$(B64 $cred.UserName)", "LOCAL_MASTER_PASSWORD_B64=$(B64 $password)", "CUSTOMER_PEPPER=$pepper")
  [IO.File]::WriteAllLines($vars, [string[]]$lines)
  $password = $null
  $cred = $null
  $env:WRANGLER_SEND_METRICS = 'false'
  & $wrangler d1 migrations apply japz-vision-local-db --local --config wrangler.jsonc --persist-to $state
  if ($LASTEXITCODE -ne 0) { throw 'Local database initialization failed.' }
  Write-Host 'Open http://localhost:8787/index.php?page=master in Chrome. Ctrl+C stops the local server.'
  & $wrangler dev --local --ip localhost --port 8787 --config wrangler.jsonc --persist-to $state
} finally {
  Remove-Item -LiteralPath $vars -Force -ErrorAction SilentlyContinue
}
