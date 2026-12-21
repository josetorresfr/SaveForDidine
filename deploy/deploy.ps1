<#
.SYNOPSIS
  Installs or updates SaveForDidine on an Ubuntu server, from a Windows PC, over SSH.

.DESCRIPTION
  Needs SSH keys already set up between this PC and the server, and Docker on the server: see README.md.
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
  Build the images on the server from this folder, instead of downloading them from Docker Hub.

.EXAMPLE
  .\deploy.ps1 savefordidine.example.org -SshUser ubuntu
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

# No double quotes in the commands: Windows PowerShell does not pass them on correctly
function Invoke-Server([string]$Command, [string]$Failure) {
    ssh -o BatchMode=yes $server $Command
    if ($LASTEXITCODE -ne 0) { throw $Failure }
}

Write-Host ">> Checking $server"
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
    $parts = 'deploy', 'keycloak'
    if ($Build) { $parts += 'server', 'web', 'apk', '.dockerignore' }  # apk: the API image offers the application
    Push-Location (Split-Path $PSScriptRoot)
    try {
        # The tar of Windows: the one of Git reads "C:" as a server name. Secrets of this PC are never sent.
        & "$env:SystemRoot\System32\tar.exe" -czf (Join-Path $work 'savefordidine.tar.gz') `
            --exclude .env --exclude 'web/.env*' --exclude node_modules --exclude dist --exclude .venv `
            --exclude __pycache__ --exclude .pytest_cache --exclude .ruff_cache $parts
        if ($LASTEXITCODE -ne 0) { throw 'The files could not be packed.' }
    }
    finally { Pop-Location }

    Push-Location $work
    try {
        scp -q -o BatchMode=yes savefordidine.tar.gz "${server}:"
        if ($LASTEXITCODE -ne 0) { throw 'The files could not be sent.' }
    }
    finally { Pop-Location }
}
finally { Remove-Item -Recurse -Force $work }

# An archive made on Windows lets everybody write: umask corrects it
Invoke-Server ("mkdir -p $folder && cd $folder && rm -rf keycloak server web didine-pictures" +
    ' && umask 022 && tar -xzf ../savefordidine.tar.gz --no-same-owner --no-same-permissions && rm ../savefordidine.tar.gz && chmod -R u=rwX,go=rX keycloak deploy/postgres deploy/Caddyfile') `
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
