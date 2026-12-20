# Summarize consecutive 600-frame intervals in a single nx2android session.
# Select a continuous song section manually. The log cannot identify the song.
param(
    [Parameter(Mandatory=$true)][string]$Log,
    [Parameter(Mandatory=$true)][ValidateRange(600,2147483647)][int]$AfterFrame,
    [Parameter(Mandatory=$true)][ValidateRange(1200,2147483647)][int]$ThroughFrame
)
if ($AfterFrame % 600 -or $ThroughFrame % 600 -or $ThroughFrame -le $AfterFrame) {
    throw 'Select increasing 600-frame boundaries.'
}
$times = @{}
$skips = @{}
$stats = @{}
$displayP99 = @{}
$latency = @{}
$present = 0
$culture = [Globalization.CultureInfo]::InvariantCulture
foreach ($line in [IO.File]::ReadLines((Resolve-Path -LiteralPath $Log).Path)) {
    if ($line -match '\[dm\]\s+([\d.]+)s \[nvn\] timing up to frame (\d+):') {
        $frame = [int]$Matches[2]
        if ($times.ContainsKey($frame)) { throw 'Multiple sessions. Use a single run.' }
        $times[$frame] = [double]::Parse($Matches[1],$culture)
    } elseif ($line -match 'replay up to present (\d+): .*no pipeline (\d+)\)') {
        $present = [int]$Matches[1]
        $skips[$present] = [long]$Matches[2]
    } elseif ($line -match 'replay per frame \(last 600\): (\d+) draws, replay ([\d.]+) ms .*GPU busy ([\d.]+) ms') {
        $stats[$present] = @([int]$Matches[1],[double]::Parse($Matches[2],$culture),[double]::Parse($Matches[3],$culture))
    } elseif ($line -match 'on-screen up to frame (\d+): .*p99 ([\d.]+) ms') {
        $displayP99[[int]$Matches[1]] = [double]::Parse($Matches[2],$culture)
    } elseif ($line -match 'latency \(last 600 frames, p50 / p90 ms\): present call to on screen ([\d.]+) / ([\d.]+)') {
        # A latency report can be absent on drivers without display timing.
        $latency[$present] = @([double]::Parse($Matches[1],$culture),[double]::Parse($Matches[2],$culture))
    }
}
$rows = for ($end = $AfterFrame + 600; $end -le $ThroughFrame; $end += 600) {
    $begin = $end - 600
    if (!$stats.ContainsKey($end) -or !$times.ContainsKey($begin) -or !$times.ContainsKey($end) -or
        !$skips.ContainsKey($begin) -or !$skips.ContainsKey($end) -or $times[$end] -le $times[$begin]) {
        throw "Missing or invalid timing data for frames after $begin."
    }
    [pscustomobject]@{
        ThroughFrame = $end
        FPS = [Math]::Round(600 / ($times[$end] - $times[$begin]),2)
        Draws = $stats[$end][0]
        ReplayMs = $stats[$end][1]
        GpuMs = $stats[$end][2]
        NoPipeline = $skips[$end] - $skips[$begin]
        # The two p99s describe separate 300-frame windows. Never average quantiles.
        FirstP99Ms = $displayP99[$end-300]
        LastP99Ms = $displayP99[$end]
        PresentP50Ms = $(if ($latency.ContainsKey($end)) { $latency[$end][0] })
        PresentP90Ms = $(if ($latency.ContainsKey($end)) { $latency[$end][1] })
    }
}
$rows
Write-Information ("Average {0:N2} FPS over {1} frames." -f (($ThroughFrame-$AfterFrame)/($times[$ThroughFrame]-$times[$AfterFrame])),($ThroughFrame-$AfterFrame)) -InformationAction Continue
