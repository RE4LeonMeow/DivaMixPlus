# Installs the Android ARM64 native build tools beside the existing launcher SDK.
$ErrorActionPreference = 'Stop'
$root = Join-Path (Split-Path $PSScriptRoot -Parent) '.toolchain'
$sdk = Join-Path $root 'sdk'
$manager = Join-Path $sdk 'cmdline-tools\12.0\bin\sdkmanager.bat'
if (!(Test-Path -LiteralPath $manager)) { throw 'Build the launcher first to install the Android SDK manager.' }
$env:JAVA_HOME = Join-Path $root 'jdk-17'
& $manager "--sdk_root=$sdk" --install 'ndk;28.2.13676358' 'cmake;3.22.1'
if ($LASTEXITCODE -ne 0) { throw 'Android SDK Manager could not finish installing the native tools.' }
$compiler = Join-Path $sdk 'ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe'
& $compiler --version
if ($LASTEXITCODE -ne 0) { throw 'Could not start the installed compiler.' }