<#
.SYNOPSIS
  For the maintainer: builds the signed Android application and saves it in deploy/apk, from where
  deploy/deploy.ps1 sends it to the server.

.DESCRIPTION
  Needs, on this PC:
    - application/android/keystore.properties, which names the signing key (application/android/README.md, "Release")
    - a JDK 21 or later (Android Studio's own is found by itself)
    - the Android SDK, with its build-tools (Android Studio installs them)
    - Python 3

  Before: increase versionCode and versionName in application/android/app/build.gradle.kts.
  Runs the unit tests, builds the release, checks its signature (and that the key is the one of the
  previous release), then writes deploy/apk/savefordidine.apk and deploy/apk/version.json.
  Commit both files, then deploy the server: the website offers the new version, and the application
  tells people that it exists.

.PARAMETER Fr
  What is new in this version, in French. Shown to people by the application.
.PARAMETER En
  What is new in this version, in English.

.EXAMPLE
  .\build\build-apk.ps1 -Fr "Recherche plus rapide" -En "Faster search"
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Fr,
    [Parameter(Mandatory)][string]$En
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$android = Join-Path $root 'application\android'
$built = Join-Path $android 'app\build\outputs\apk\release\app-release.apk'
$previous = Join-Path $root 'deploy\apk\savefordidine.apk'

if (-not (Test-Path (Join-Path $android 'keystore.properties'))) {
    throw 'application/android/keystore.properties is missing: without the signing key, no phone accepts the APK. See "Release" in application/android/README.md.'
}

# Android Studio's Java and SDK, when nothing else is set
if (-not $env:JAVA_HOME -and -not (Get-Command java -ErrorAction SilentlyContinue)) {
    $jbr = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
    if (-not (Test-Path $jbr)) { throw 'No Java found: install Android Studio, or set JAVA_HOME to a JDK 21 or later.' }
    $env:JAVA_HOME = $jbr
}
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (-not (Test-Path $env:ANDROID_HOME)) { throw "No Android SDK in ${env:ANDROID_HOME}: install it with Android Studio, or set ANDROID_HOME." }
$apksigner = Get-ChildItem (Join-Path $env:ANDROID_HOME 'build-tools\*\apksigner.bat') -ErrorAction SilentlyContinue |
    Sort-Object { try { [version]($_.Directory.Name -replace '-.*') } catch { [version]'0.0' } } | Select-Object -Last 1
if (-not $apksigner) { throw 'apksigner is missing: install the "Android SDK Build-Tools" with the SDK Manager of Android Studio.' }

function Get-Certificate([string]$Apk) {
    $out = & $apksigner.FullName verify --print-certs $Apk
    if ($LASTEXITCODE -ne 0) { throw "$Apk is not correctly signed." }
    $digest = $out | Select-String 'certificate SHA-256 digest: (\S+)' | Select-Object -First 1
    if (-not $digest) { throw "No certificate found in $Apk." }
    $digest.Matches[0].Groups[1].Value
}

Write-Host '>> Testing and building the application'
Push-Location $android
try {
    if (Test-Path $built) { Remove-Item $built }
    .\gradlew.bat --no-daemon testDebugUnitTest assembleRelease
    if ($LASTEXITCODE -ne 0) { throw 'The tests or the build failed: nothing was saved.' }
}
finally { Pop-Location }
if (-not (Test-Path $built)) { throw "No signed APK at ${built}: check keystore.properties." }

Write-Host '>> Checking the signature'
$certificate = Get-Certificate $built
if (Test-Path $previous) {
    # Phones only accept an update signed with the same key
    if ((Get-Certificate $previous) -ne $certificate) {
        throw 'This APK is not signed with the key of the previous release: phones would refuse the update. Nothing was saved.'
    }
}
Write-Host "Certificate SHA-256: $certificate"

Write-Host '>> Saving it in deploy/apk'
python (Join-Path $PSScriptRoot 'publish_apk.py') $built --fr $Fr --en $En
if ($LASTEXITCODE -ne 0) { throw 'The APK could not be saved in deploy/apk.' }

Write-Host 'Done. Commit deploy/apk/savefordidine.apk and deploy/apk/version.json, then run deploy/deploy.ps1.' -ForegroundColor Green
