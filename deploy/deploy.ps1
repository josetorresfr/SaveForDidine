<#
.SYNOPSIS
  Installs or updates SaveForDidine on an Ubuntu server of your choice, from a Windows PC, over SSH.

.DESCRIPTION
  Needs SSH keys already set up between this PC and the server, and Docker on the server: see README.md.
  Sends this folder (with the Android application in apk/) and application/keycloak, then starts the server
  with the images of Docker Hub (https://hub.docker.com/u/josetorrescourriel), or builds them with -Build.
  Safe to run again: secrets and data are kept, and the databases are copied before an update.

.PARAMETER Domain
  Public name of the site. Its DNS record must already point to the server.
.PARAMETER SshUser
  Account on the server: root, or a member of its "docker" group.
.PARAMETER SshHost
  Name or address for SSH, when it is not the domain.
.PARAMETER ExistingProxy
  The server already has a reverse proxy: do not start Caddy. Only used by the first installation.
.PARAMETER Build
  Build the images on the server from the application folder, instead of downloading them from Docker Hub.

.EXAMPLE
  .\deploy\deploy.ps1 savefordidine.example.org -SshUser ubuntu
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)]
    [ValidatePattern('^[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$')]
    [string]$Domain,
    [ValidatePattern('^[a-z_][a-z0-9_-]*$')]
    [string]$SshUser = 'root',
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9.:-]*$')]
    [string]$SshHost = $Domain,
    [switch]$ExistingProxy,
    [switch]$Build
)

$ErrorActionPreference = 'Stop'
$Domain = $Domain.ToLowerInvariant()
$server = "$SshUser@$SshHost"
$url = "https://$Domain"
$folder = 'savefordidine'  # in the home folder of the SSH account
$root = Split-Path $PSScriptRoot
$apk = Join-Path $PSScriptRoot 'apk\savefordidine.apk'

# Every 15 seconds, ssh and scp check that the server still answers, and give up after a minute of silence:
# a connection that hangs then fails instead of blocking the script for ever.
$sshOptions = '-o', 'BatchMode=yes', '-o', 'ServerAliveInterval=15', '-o', 'ServerAliveCountMax=4'

# No double quotes in the commands: Windows PowerShell does not pass them on correctly.
# Docker writes its progress to stderr. When the output of this script is redirected (to a log file, *>&1),
# Windows PowerShell 5.1 turns each such line into an error, and 'Stop' would end the script at the first one:
# here, only the exit code of ssh decides.
function Invoke-Server([string]$Command, [string]$Failure) {
    $ErrorActionPreference = 'Continue'
    ssh @sshOptions $server $Command 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw $Failure }
}

Write-Host ">> Checking $server"
if (Test-Path $apk) {
    $release = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot 'apk\version.json') | ConvertFrom-Json
    Write-Host "   Android application: version $($release.version_name)"
}
else { Write-Warning 'No Android application in deploy/apk: the download page will say that none is available yet. build/build-apk.ps1 makes it.' }
try { [void][Net.Dns]::GetHostAddresses($Domain) }
catch { throw "$Domain has no DNS record yet: create it first, pointing to the server." }
Invoke-Server 'true' "SSH does not work with a key. Run 'ssh $server' once to see why, and follow 'SSH keys' in deploy/README.md."
Invoke-Server 'docker compose version && docker info >/dev/null && python3 --version' "Docker, Compose or Python 3 is missing on the server, or $SshUser may not use Docker."
# An installation belongs to one address: changing it needs more than a new deployment
Invoke-Server "test ! -f $folder/deploy/.env || grep -qx 'PUBLIC_URL=$url' $folder/deploy/.env" "The server already has an installation for another address: see PUBLIC_URL in ~/$folder/deploy/.env."

$work = Join-Path ([IO.Path]::GetTempPath()) ('savefordidine-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $work | Out-Null
try {
    Write-Host '>> Sending the files'
    # deploy holds the Android application too, in deploy/apk
    $parts = 'deploy', 'application/keycloak'
    if ($Build) { $parts += 'application/server', 'application/web', '.dockerignore' }
    Push-Location $root
    try {
        # The tar of Windows: the one of Git reads "C:" as a server name. Secrets of this PC are never sent.
        & "$env:SystemRoot\System32\tar.exe" -czf (Join-Path $work 'savefordidine.tar.gz') `
            --exclude .env --exclude 'application/web/.env*' --exclude node_modules --exclude dist --exclude .venv `
            --exclude __pycache__ --exclude .pytest_cache --exclude .ruff_cache $parts
        if ($LASTEXITCODE -ne 0) { throw 'The files could not be packed.' }
    }
    finally { Pop-Location }

    Push-Location $work
    $ErrorActionPreference = 'Continue'  # same reason as in Invoke-Server
    try {
        scp -q @sshOptions savefordidine.tar.gz "${server}:" 2>&1 | ForEach-Object { "$_" }
        if ($LASTEXITCODE -ne 0) { throw 'The files could not be sent.' }
    }
    finally { Pop-Location; $ErrorActionPreference = 'Stop' }
}
finally { Remove-Item -Recurse -Force $work }

# An archive made on Windows lets everybody write: umask corrects it
# The folders of the layout before application/ are removed too; deploy/.env and the data stay.
# deploy/apk is emptied, not removed: the running API container sees that very folder.
Invoke-Server ("mkdir -p $folder && cd $folder && rm -rf application keycloak server web didine-pictures apk && rm -f deploy/apk/*" +
    ' && umask 022 && tar -xzf ../savefordidine.tar.gz --no-same-owner --no-same-permissions && rm ../savefordidine.tar.gz && chmod -R u=rwX,go=rX application deploy/postgres deploy/Caddyfile deploy/apk') `
    'The files could not be unpacked.'

$proxy = if ($ExistingProxy) { '--existing-proxy' } else { '' }
Invoke-Server "cd $folder/deploy && { test -f .env || python3 init_env.py $url $proxy; }" 'The settings could not be created.'

Write-Host '>> Preparing the images'
if ($Build) { Invoke-Server "cd $folder/deploy && docker compose build" 'The images could not be built.' }
else { Invoke-Server "cd $folder/deploy && docker compose pull -q" 'The images could not be downloaded. To build them on the server instead, add -Build.' }

# Nothing to copy on a first installation
Invoke-Server ("cd $folder/deploy && if docker compose ps -q postgres | grep -q .; then umask 077 && mkdir -p ../backups &&" +
    ' docker compose exec -T postgres pg_dumpall -U postgres > ../backups/before-$(date +%Y%m%d-%H%M%S).sql; fi') `
    'The databases could not be copied: the update was not started.'

Write-Host '>> Starting'
Invoke-Server "cd $folder/deploy && docker compose up -d --no-build --quiet-pull --remove-orphans" "The server does not start. See: ssh $server 'cd $folder/deploy && docker compose logs --tail 100'"
Invoke-Server "cd $folder/deploy && test `$(docker wait `$(docker compose ps -aq keycloak-setup)) = 0" "Keycloak could not be set up. See: ssh $server 'cd $folder/deploy && docker compose logs keycloak-setup'"
if (Test-Path $apk) {
    Invoke-Server "cd $folder/deploy && docker compose exec -T api test -r /app/apk/savefordidine.apk" 'The server does not see the Android application in ~/savefordidine/deploy/apk.'
}

Write-Host ">> Checking $url"
$code = ''
foreach ($i in 1..30) {
    $code = curl.exe -s -o NUL -m 10 -w '%{http_code}' "$url/api/v1/health"
    if ($code -eq '200') { break }
    Start-Sleep -Seconds 3
}
if ($code -ne '200') { throw "Started, but $url answers '$code'. Check the DNS record, ports 80 and 443, and the reverse proxy." }
Write-Host "OK: $url" -ForegroundColor Green
Write-Host "Next: create the accounts, see 'Accounts' in deploy/README.md."
if (Test-Path $apk) { Write-Host "Then, on the phone: sign in at $url and open $url/download to install the application." }
