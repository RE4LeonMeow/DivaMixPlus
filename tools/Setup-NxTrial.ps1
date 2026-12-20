# Prepare the official nx2android v0.5.0 Windows bundle for a private test build.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\.toolchain')).Path
$bundle = Join-Path $root 'nx2android-v0.5.0\nx2android'
$app = Join-Path $bundle 'nx2android.exe'
if (!(Test-Path -LiteralPath $app)) { throw "Expected the extracted Windows bundle at $bundle" }

$settings = Join-Path $root 'nx2android-settings'
$tools = Join-Path $settings 'nx2android\toolchains'
$dotnet = Join-Path $tools 'dotnet\dotnet.exe'
$originalAppData = $env:APPDATA
$originalCliHome = $env:DOTNET_CLI_HOME
$originalPackages = $env:NUGET_PACKAGES
try {
    # Python's ZIP extractor needs the extended local path for the NDK's deep directories.
    $env:APPDATA = '\\?\' + $settings
    $missing = @()
    if (!(Test-Path -LiteralPath (Join-Path $tools 'android-ndk-r27c\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'))) {
        $missing += 'ndk'
    }
    if (!(Test-Path -LiteralPath $dotnet)) { $missing += 'dotnet' }
    if ($missing.Count) {
        & $app -m porter tools --download --only ($missing -join ',') --progress lines
        if ($LASTEXITCODE -ne 0) { throw 'nx2android could not install its build tools.' }
    }

    $env:APPDATA = $originalAppData
    $env:DOTNET_CLI_HOME = Join-Path $root 'nx-dotnet'
    $env:NUGET_PACKAGES = Join-Path $root 'nx-nuget'
    foreach ($project in 'dm\tools\nx_extract\nx_extract.csproj', 'dm\gfx\tools\dmsh_xlate\dmsh_xlate.csproj') {
        & $dotnet restore (Join-Path $bundle "nxnative\$project") --source 'https://api.nuget.org/v3/index.json'
        if ($LASTEXITCODE -ne 0) { throw "Could not restore $project" }
    }
    Write-Host 'nx2android build tools and project dependencies are ready.'
} finally {
    $env:APPDATA = $originalAppData
    $env:DOTNET_CLI_HOME = $originalCliHome
    $env:NUGET_PACKAGES = $originalPackages
}
