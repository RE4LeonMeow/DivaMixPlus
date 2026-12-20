$ErrorActionPreference='Stop'
$t=Join-Path $PSScriptRoot '../.toolchain'
$inputPath=Join-Path $PSScriptRoot '../../tetooo.mp4'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$async=[System.WindowsRuntimeSystemExtensions].GetMethods()|Where-Object {$_.Name -eq "AsTask" -and $_.GetParameters().Length -eq 1}
function Complete-VideoOperation($op,[Type]$type){
 $method=$async|Where-Object {$_.IsGenericMethod -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'}|Select-Object -First 1
 $task=$method.MakeGenericMethod($type).Invoke($null,@($op))
 $task.GetAwaiter().GetResult()
}
$storage=[Windows.Storage.StorageFile,Windows.Storage,ContentType=WindowsRuntime]
$null=[Windows.Media.MediaProperties.MediaEncodingProfile,Windows.Media.MediaProperties,ContentType=WindowsRuntime]
$null=[Windows.Media.Transcoding.MediaTranscoder,Windows.Media.Transcoding,ContentType=WindowsRuntime]
$src=Complete-VideoOperation ($storage::GetFileFromPathAsync((Resolve-Path $inputPath).Path)) $storage
$outfile=Join-Path (Resolve-Path $t) 'tetooo-mobile.building.mp4'
if(!(Test-Path $outfile)){New-Item $outfile -ItemType File|Out-Null}
$dest=Complete-VideoOperation ($storage::GetFileFromPathAsync($outfile)) $storage
$settings=[Windows.Media.MediaProperties.MediaEncodingProfile]::CreateMp4([Windows.Media.MediaProperties.VideoEncodingQuality]::HD720p)
$settings.Video.Width=720
$settings.Video.Height=1280
$settings.Video.FrameRate.Numerator=30
$settings.Video.FrameRate.Denominator=1
$settings.Video.Bitrate=4200000
$settings.Audio.SampleRate=44100
$converter=[Windows.Media.Transcoding.MediaTranscoder]::new()
$converter.AlwaysReencode=$true
$converter.HardwareAccelerationEnabled=$false
$plan=Complete-VideoOperation ($converter.PrepareFileTranscodeAsync($src,$dest,$settings)) ([Windows.Media.Transcoding.PrepareTranscodeResult])
if(!$plan.CanTranscode){throw $plan.FailureReason}
$method=$async|Where-Object {$_.IsGenericMethod -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncActionWithProgress`1'}|Select-Object -First 1
$task=$method.MakeGenericMethod([double]).Invoke($null,@($plan.TranscodeAsync()))
$task.GetAwaiter().GetResult()
if((Get-Item $outfile).Length -lt 100000){throw "Video transcoding failed."}
Move-Item -LiteralPath $outfile -Destination (Join-Path $t 'tetooo-mobile.mp4') -Force
