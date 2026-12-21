<#
.SYNOPSIS
  For the maintainer: builds the server's two images (api and web) for Intel/AMD and ARM servers, and
  publishes them on Docker Hub: https://hub.docker.com/u/josetorrescourriel

.DESCRIPTION
  Before: write the new version in deploy/compose.yaml, commit, and run "docker login" once on this PC.
  Needs Docker Desktop (with buildx) and Node.js 24.
  The images are PUBLIC. Nothing is published unless the website tests pass and both images build.
  The server, Android and end-to-end tests run on GitHub: check that they passed for this commit.

.EXAMPLE
  .\build\build-server.ps1 0.1.0
  .\build\build-server.ps1 0.1.0 -DryRun    tests and builds, publishes nothing
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string]$Version,
    [ValidatePattern('^[a-z0-9]+$')]
    [string]$Account = 'josetorrescourriel',
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'

function Assert-Success([string]$Step) {
    if ($LASTEXITCODE -ne 0) { throw "$Step failed: nothing was published." }
}

Push-Location (Split-Path $PSScriptRoot)
try {
    $compose = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '..\deploy\compose.yaml'))
    if ([regex]::Matches($compose, [regex]::Escape("`${SFD_VERSION:-$Version}")).Count -ne 2) {
        throw "deploy/compose.yaml does not name version $Version for both images: change it and commit first."
    }
    $changes = git status --porcelain
    Assert-Success 'git status'
    if ($changes) {
        if (-not $DryRun) { throw 'There are uncommitted changes: commit them first, so that the images match the code.' }
        Write-Warning 'There are uncommitted changes: a real release would stop here.'
    }
    if (-not $DryRun) {
        # A published version never changes
        # Windows PowerShell would stop on the error text expected here
        $ErrorActionPreference = 'Continue'
        docker buildx imagetools inspect "$Account/savefordidine-web:$Version" *> $null
        $published = $LASTEXITCODE -eq 0
        $ErrorActionPreference = 'Stop'
        if ($published) { throw "Version $Version is already published: choose a new number." }
    }

    Write-Host '>> Testing the website'
    Push-Location application/web
    try {
        npm ci --no-audit --no-fund; Assert-Success 'npm ci'
        npm run lint; Assert-Success 'Website style check'
        npm test; Assert-Success 'Website tests'
    }
    finally { Pop-Location }

    # Both are built before the first is published; the second pass takes everything from the cache
    $revision = git rev-parse HEAD
    $outputs = if ($DryRun) { , 'type=cacheonly' } else { 'type=cacheonly', 'type=registry' }
    foreach ($output in $outputs) {
        foreach ($image in @{ name = 'api'; file = 'application/server/Dockerfile' }, @{ name = 'web'; file = 'application/web/Dockerfile' }) {
            $tag = "$Account/savefordidine-$($image.name)"
            Write-Host ">> $(if ($output -eq 'type=registry') { 'Publishing' } else { 'Building' }) $tag"
            docker buildx build --platform linux/amd64,linux/arm64 -f $image.file `
                -t "${tag}:$Version" -t "${tag}:latest" --output $output `
                --label 'org.opencontainers.image.source=https://github.com/josetorresfr/SaveForDidine' `
                --label "org.opencontainers.image.version=$Version" `
                --label "org.opencontainers.image.revision=$revision" .
            if ($LASTEXITCODE -ne 0) { throw "$tag failed ($output)." }
        }
    }
}
finally { Pop-Location }

if ($DryRun) { Write-Host 'Dry run finished: nothing was published.' -ForegroundColor Green }
else {
    Write-Host "Published: version $Version" -ForegroundColor Green
    Write-Host "Last step, so that people can get the matching files: git tag v$Version; git push origin v$Version"
}
