# Private, experimental US 1.0.6 build. The generated APK contains game-derived code.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$source = Split-Path $PSScriptRoot -Parent
$root = Join-Path $source '.toolchain'
$games = (Resolve-Path (Join-Path $source '..\roms')).Path
$output = Join-Path $games 'nx2android-1.0.6'
$app = Join-Path $root 'nx2android-v0.5.0\nx2android\nx2android.exe'
$settings = Join-Path $root 'nx2android-settings'
$tools = Join-Path $settings 'nx2android\toolchains'
$keys = Join-Path $games 'keys\prod.keys'
if (!(Test-Path -LiteralPath $keys)) { throw "Expected your local keyset at $keys" }

$oldAppData = $env:APPDATA
$oldCliHome = $env:DOTNET_CLI_HOME
$oldPackages = $env:NUGET_PACKAGES
$oldPath = $env:PATH
try {
    $env:APPDATA = $settings
    $env:DOTNET_CLI_HOME = Join-Path $root 'nx-dotnet'
    $env:NUGET_PACKAGES = Join-Path $root 'nx-nuget'
    $env:PATH = (Join-Path $tools 'dotnet') + ';' + (Join-Path $root 'sdk\platform-tools') + ';' + $oldPath
    # The downloader saves its extended extraction paths. MSBuild needs ordinary paths.
    & $app -m porter config dotnet (Join-Path $tools 'dotnet\dotnet.exe')
    if ($LASTEXITCODE -ne 0) { throw 'Could not configure the .NET SDK.' }
    & $app -m porter config ndk (Join-Path $tools 'android-ndk-r27c')
    if ($LASTEXITCODE -ne 0) { throw 'Could not configure the NDK.' }
    & $app -m porter config out $games
    if ($LASTEXITCODE -ne 0) { throw 'Could not configure the private build location.' }
    & $app -m porter port $games --keys $keys --out $output --experimental --package xyz.divamix.meow --jobs 2 --progress lines
    if ($LASTEXITCODE -ne 0) { throw 'Experimental port stopped. See the failed stage above.' }
    & $app (Join-Path $PSScriptRoot 'Package-NxTrial.py')
    if ($LASTEXITCODE -ne 0) { throw 'Could not package the DivaMix+ launcher and native runtime together.' }
} finally {
    $env:APPDATA = $oldAppData
    $env:DOTNET_CLI_HOME = $oldCliHome
    $env:NUGET_PACKAGES = $oldPackages
    $env:PATH = $oldPath
}
