# Run from a fresh Windows PowerShell process. Settings apply to this process only.
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$cache = Join-Path $project '.toolchain'
$null = New-Item -ItemType Directory -Force -Path $cache
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Install-Archive($Name, $Url, $Sha256, $Destination) {
    $stamp = Join-Path $Destination '.installed'
    if (Test-Path -LiteralPath $stamp) { return }
    $archive = Join-Path $cache "$Name.zip"
    Write-Host "Downloading $Name"
    & curl.exe --fail --location --retry 2 --output $archive $Url
    if ($LASTEXITCODE -ne 0) { throw "Download failed for $Name." }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $Sha256) {
        throw "The checksum for $Name did not match."
    }
    $null = New-Item -ItemType Directory -Force -Path $Destination
    & tar.exe -xf $archive --strip-components 1 -C $Destination
    if ($LASTEXITCODE -ne 0) { throw "Extraction failed for $Name." }
    Set-Content -LiteralPath $stamp -Value $Sha256
    Remove-Item -LiteralPath $archive
}

$jdk = Join-Path $cache 'jdk-17'
if (!(Test-Path -LiteralPath (Join-Path $jdk '.installed'))) {
    $releases = Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $package = @($releases)[0].binary.package
    Install-Archive 'Temurin-17' $package.link $package.checksum $jdk
}
$gradle = Join-Path $cache 'gradle-8.9'
if (!(Test-Path -LiteralPath (Join-Path $gradle '.installed'))) {
    $url = 'https://services.gradle.org/distributions/gradle-8.9-bin.zip'
    $hash = (Invoke-RestMethod "$url.sha256").Trim()
    Install-Archive 'Gradle-8.9' $url $hash $gradle
}
$sdk = Join-Path $cache 'sdk'
$cli = Join-Path $sdk 'cmdline-tools\12.0'
Install-Archive 'Android-command-line-tools' 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' '4d6931209eebb1bfb7c7e8b240a6a3cb3ab24479ea294f3539429574b1eec862' $cli

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:GRADLE_USER_HOME = Join-Path $cache 'gradle-cache'
$manager = Join-Path $cli 'bin\sdkmanager.bat'
& $manager "--sdk_root=$sdk" 'platform-tools' 'platforms;android-35' 'build-tools;34.0.0'
if ($LASTEXITCODE -ne 0 -or !(Test-Path (Join-Path $sdk 'platforms\android-35\android.jar')) -or
    !(Test-Path (Join-Path $sdk 'build-tools\34.0.0\aapt2.exe'))) {
    throw 'SDK installation did not finish. Check the download and license prompts above.'
}
& (Join-Path $gradle 'bin\gradle.bat') --project-dir $project :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw 'Launcher build failed.' }
Write-Host (Join-Path $project 'app\build\outputs\apk\debug\app-debug.apk')
