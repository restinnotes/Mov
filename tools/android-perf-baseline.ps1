<#
.SYNOPSIS
    Mov. Android 多维度真机性能基线抓取与 MovPerf 埋点控制脚本（P0-P4 全链路闭环）
.DESCRIPTION
    配合 MovPerfDiagnostics（Logcat 标签 MovPerf）与 LowPowerDiagnostics（NeriPower），
    一键开关真机埋点并按 P0-P4 采集：
    - P0: 搜索可用率/风控率、起播首次成功率/重试率/回退率、Rebuffer/报错/Seek 稳定、暂停同步
    - P1: 搜索 TTFR & 全量（P50/P95/Max）、端到端点击→出声 TTFA 分段（含点下→进播放器）、Seek 耗时
    - P2: 冷启动 TTID、大歌单首屏就绪、渲染帧率（gfxinfo）
    - P3: 内存 PSS、Offload 功耗状态、预取与缓存命中率、磁盘占用
.EXAMPLE
    .\tools\android-perf-baseline.ps1 -Action enable -ClearLogs
    .\tools\android-perf-baseline.ps1 -Action capture -Label before-opt
    .\tools\android-perf-baseline.ps1 -Action capture -Label coldstart-check -ColdStartRuns 5
    .\tools\android-perf-baseline.ps1 -Action disable
#>

[CmdletBinding()]
param(
    [ValidateSet("enable", "disable", "status", "capture")]
    [string]$Action = "capture",

    [string]$PackageName = "moe.ouom.neriplayer.classical",
    [string]$MainActivity = "moe.ouom.neriplayer.activity.MainActivity",
    [string]$Label = "baseline",
    [int]$ColdStartRuns = 0,
    [string]$DeviceSerial = "",
    [switch]$ClearLogs
)

$ErrorActionPreference = "Stop"

# 1. 查找 adb
$adb = "adb"
if (Get-Command adb -CommandType Application -ErrorAction SilentlyContinue) {
    $adb = (Get-Command adb -CommandType Application).Source
} elseif (Test-Path "D:\Android\Sdk\platform-tools\adb.exe") {
    $adb = "D:\Android\Sdk\platform-tools\adb.exe"
}

$deviceLines = @(& $adb devices | Select-String -Pattern "\bdevice$")
if ($deviceLines.Count -eq 0) {
    Write-Error "未检测到已连接的 Android 设备，请检查 USB/无线 ADB 连接与授权。"
    exit 1
}
if ([string]::IsNullOrWhiteSpace($DeviceSerial)) {
    $DeviceSerial = ($deviceLines[0].ToString() -split "\s+")[0]
}
$adbPrefix = @("-s", $DeviceSerial)

function Invoke-AdbRaw([string[]]$Arguments) {
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $fullArgs = $adbPrefix + $Arguments
        $out = & $adb @fullArgs 2>&1
        $code = $LASTEXITCODE
        return @{
            ExitCode = $code
            Lines = @($out | ForEach-Object { $_.ToString() })
            Text = (($out | ForEach-Object { $_.ToString() }) -join "`n")
        }
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Get-Prop([string]$Name) {
    $res = Invoke-AdbRaw @("shell", "getprop", $Name)
    $val = $res.Text.Trim()
    if ([string]::IsNullOrWhiteSpace($val)) { return "<unset>" }
    return $val
}

function Get-Percentile([double[]]$Values, [double]$Pct) {
    if ($null -eq $Values -or $Values.Count -eq 0) { return $null }
    $sorted = @($Values | Sort-Object)
    $n = $sorted.Count
    if ($n -eq 1) { return [math]::Round([double]$sorted[0], 1) }
    $idx = ($Pct / 100.0) * ($n - 1)
    $lo = [int][math]::Floor($idx)
    $hi = [int][math]::Ceiling($idx)
    if ($lo -eq $hi) { return [math]::Round([double]$sorted[$lo], 1) }
    $frac = $idx - $lo
    return [math]::Round(([double]$sorted[$lo] * (1.0 - $frac) + [double]$sorted[$hi] * $frac), 1)
}

function Format-LatencyStats([double[]]$Values, [double]$SlowThresholdMs = 2000.0) {
    if ($null -eq $Values -or $Values.Count -eq 0) { return "暂无" }
    $p50 = Get-Percentile $Values 50
    $p95 = Get-Percentile $Values 95
    $max = [math]::Round(($Values | Measure-Object -Maximum).Maximum, 1)
    $slowCount = @($Values | Where-Object { $_ -gt $SlowThresholdMs }).Count
    $slowPct = [math]::Round(($slowCount * 100.0) / $Values.Count, 1)
    return "P50 **${p50} ms** / P95 **${p95} ms** / Max ${max} ms (>$SlowThresholdMs ms: $slowCount/$($Values.Count) = ${slowPct}%)"
}

function Parse-KvFields([string]$Line) {
    $map = @{}
    foreach ($m in [regex]::Matches($Line, '([A-Za-z0-9_]+)=([^\s]+)')) {
        $map[$m.Groups[1].Value] = $m.Groups[2].Value
    }
    return $map
}

if ($Action -eq "enable") {
    Invoke-AdbRaw @("shell", "setprop", "log.tag.MovPerf", "DEBUG") | Out-Null
    if ($ClearLogs) {
        Invoke-AdbRaw @("logcat", "-c") | Out-Null
        Invoke-AdbRaw @("shell", "dumpsys", "gfxinfo", $PackageName, "reset") | Out-Null
    }
    $cur = Get-Prop "log.tag.MovPerf"
    Write-Host "==> MovPerf 埋点已开启 (device=$DeviceSerial, log.tag.MovPerf=$cur)" -ForegroundColor Green
    if ($ClearLogs) {
        Write-Host "==> 已清空 logcat 与 gfxinfo 计数器。" -ForegroundColor Cyan
    }
    exit 0
}

if ($Action -eq "disable") {
    Invoke-AdbRaw @("shell", "setprop", "log.tag.MovPerf", "INFO") | Out-Null
    $cur = Get-Prop "log.tag.MovPerf"
    Write-Host "==> MovPerf 埋点已关闭 (device=$DeviceSerial, log.tag.MovPerf=$cur)" -ForegroundColor Green
    exit 0
}

$model = Get-Prop "ro.product.model"
$androidVer = Get-Prop "ro.build.version.release"
$sdkInt = Get-Prop "ro.build.version.sdk"
$movPerfProp = Get-Prop "log.tag.MovPerf"
$pkgDump = (Invoke-AdbRaw @("shell", "dumpsys", "package", $PackageName)).Text
$versionName = if ($pkgDump -match 'versionName=([^\r\n]+)') { $Matches[1].Trim() } else { "unknown" }
$versionCode = if ($pkgDump -match 'versionCode=(\d+)') { $Matches[1].Trim() } else { "unknown" }

if ($Action -eq "status") {
    Write-Host "Device      : $DeviceSerial / $model (Android $androidVer / SDK $sdkInt)" -ForegroundColor Cyan
    Write-Host "Package     : $PackageName ($versionName / $versionCode)" -ForegroundColor Cyan
    Write-Host "MovPerf Prop: log.tag.MovPerf=$movPerfProp" -ForegroundColor Cyan
    exit 0
}

# === Action: capture ===
$now = Get-Date
$timestamp = $now.ToString("yyyyMMdd-HHmmss")
$safeLabel = ($Label -replace '[^A-Za-z0-9_-]', '_')
$repoRoot = Split-Path -Parent $PSScriptRoot
$outputDir = Join-Path $repoRoot "perf-results\$timestamp-$safeLabel"
New-Item -ItemType Directory -Path $outputDir -Force | Out-Null

Write-Host "==> 正在抓取真机多维基线 -> $outputDir (device=$DeviceSerial)" -ForegroundColor Cyan

# 1. 抓取当前活跃会话的 gfxinfo / meminfo / logcat
$gfxRaw = (Invoke-AdbRaw @("shell", "dumpsys", "gfxinfo", $PackageName)).Text
Set-Content -LiteralPath (Join-Path $outputDir "dumpsys-gfxinfo.txt") -Value $gfxRaw -Encoding UTF8

$memRaw = (Invoke-AdbRaw @("shell", "dumpsys", "meminfo", $PackageName)).Text
Set-Content -LiteralPath (Join-Path $outputDir "dumpsys-meminfo.txt") -Value $memRaw -Encoding UTF8

$movPerfLines = (Invoke-AdbRaw @("logcat", "-d", "-v", "time", "-s", "MovPerf:D")).Lines
Set-Content -LiteralPath (Join-Path $outputDir "logcat-movperf.txt") -Value ($movPerfLines -join "`r`n") -Encoding UTF8

$neriPowerLines = (Invoke-AdbRaw @("logcat", "-d", "-v", "time", "-s", "NeriPower:I")).Lines
Set-Content -LiteralPath (Join-Path $outputDir "logcat-neripower.txt") -Value ($neriPowerLines -join "`r`n") -Encoding UTF8

# 2. 尝试采集私有目录数据库与缓存大小
$storageInfo = ""
$runAsRes = Invoke-AdbRaw @("shell", "run-as $PackageName sh -c 'du -sk databases no_backup cache files 2>/dev/null; ls -la databases no_backup 2>/dev/null'")
if ($runAsRes.ExitCode -eq 0 -and -not ($runAsRes.Text -match 'not debuggable|Permission denied|unknown package')) {
    $storageInfo = $runAsRes.Text.Trim()
} else {
    $storageInfo = "Release 构建无法使用 adb run-as 读取私有目录。"
}
Set-Content -LiteralPath (Join-Path $outputDir "storage-info.txt") -Value $storageInfo -Encoding UTF8

# 3. 可选：多轮冷启动 TTID 测量
$coldStartTotals = @()
$coldStartRawLines = @()
if ($ColdStartRuns -gt 0) {
    Write-Host "==> 正在执行 $ColdStartRuns 轮冷启动 TTID 测试..." -ForegroundColor Yellow
    for ($i = 1; $i -le $ColdStartRuns; $i++) {
        Invoke-AdbRaw @("shell", "am", "force-stop", $PackageName) | Out-Null
        Start-Sleep -Milliseconds 900
        $res = (Invoke-AdbRaw @("shell", "am", "start", "-W", "-n", "$PackageName/$MainActivity")).Text
        $coldStartRawLines += "=== Run $i ===`r`n$res"
        if ($res -match 'TotalTime:\s*(\d+)') {
            $t = [int]$Matches[1]
            $coldStartTotals += $t
            Write-Host "    Run $i TotalTime: ${t} ms" -ForegroundColor Gray
        }
        Start-Sleep -Milliseconds 1200
    }
    Set-Content -LiteralPath (Join-Path $outputDir "coldstart-runs.txt") -Value ($coldStartRawLines -join "`r`n") -Encoding UTF8
}

# 4. 解析关键指标
$totalFrames = if ($gfxRaw -match 'Total frames rendered:\s*(\d+)') { $Matches[1] } else { "N/A" }
$jankyFrames = if ($gfxRaw -match 'Janky frames:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "N/A" }
$p50 = if ($gfxRaw -match '50th percentile:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "N/A" }
$p90 = if ($gfxRaw -match '90th percentile:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "N/A" }
$p95 = if ($gfxRaw -match '95th percentile:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "N/A" }
$p99 = if ($gfxRaw -match '99th percentile:\s*([^\r\n]+)') { $Matches[1].Trim() } else { "N/A" }
$missedVsync = if ($gfxRaw -match 'Number Missed Vsync:\s*(\d+)') { $Matches[1] } else { "N/A" }
$slowUiThread = if ($gfxRaw -match 'Number Slow UI thread:\s*(\d+)') { $Matches[1] } else { "N/A" }
$slowBitmapUploads = if ($gfxRaw -match 'Number Slow bitmap uploads:\s*(\d+)') { $Matches[1] } else { "N/A" }
$slowDrawCommands = if ($gfxRaw -match 'Number Slow issue draw commands:\s*(\d+)') { $Matches[1] } else { "N/A" }

$totalPssKb = if ($memRaw -match 'TOTAL PSS:\s*(\d+)') { [int]$Matches[1] } elseif ($memRaw -match 'TOTAL\s+(\d+)\s+') { [int]$Matches[1] } else { -1 }
$nativeHeapKb = if ($memRaw -match 'Native Heap\s+(\d+)') { [int]$Matches[1] } else { -1 }
$dalvikHeapKb = if ($memRaw -match 'Dalvik Heap\s+(\d+)') { [int]$Matches[1] } else { -1 }
$totalPssMb = if ($totalPssKb -ge 0) { "{0:N1} MB" -f ($totalPssKb / 1024.0) } else { "进程未运行" }
$nativeHeapMb = if ($nativeHeapKb -ge 0) { "{0:N1} MB" -f ($nativeHeapKb / 1024.0) } else { "N/A" }
$dalvikHeapMb = if ($dalvikHeapKb -ge 0) { "{0:N1} MB" -f ($dalvikHeapKb / 1024.0) } else { "N/A" }

# 4c. MovPerf 事件解析
$searchSamples = @()
$resolveOutcomes = @()
$ttfaSamples = @()
$ttfaAdvanceSamples = @()
$seekSamples = @()
$firstFrameValues = @()
$playlistOpenValues = @()
$pauseDrifts = @()
$rebufferDurations = @()
$errorLines = @()
$latestPrefetch = $null
$latestPartitionCache = $null
$latestCoverColorCache = $null
$latestTrim = $null

foreach ($line in $movPerfLines) {
    if ($line -notmatch 'event=([A-Za-z0-9_]+)') { continue }
    $ev = $Matches[1]
    $kv = Parse-KvFields $line
    switch ($ev) {
        "search_perf" {
            $searchSamples += [pscustomobject]@{
                mode      = if ($kv.ContainsKey("mode")) { $kv["mode"] } else { "unknown" }
                source    = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                catalogMs = if ($kv.ContainsKey("catalogMs")) { [double]$kv["catalogMs"] } else { -1 }
                ttfrMs    = if ($kv.ContainsKey("ttfrMs")) { [double]$kv["ttfrMs"] } else { -1 }
                fullMs    = if ($kv.ContainsKey("fullMs")) { [double]$kv["fullMs"] } else { -1 }
                items     = if ($kv.ContainsKey("items")) { [int]$kv["items"] } else { 0 }
                expanded  = if ($kv.ContainsKey("expanded")) { [int]$kv["expanded"] } else { 0 }
                outcome   = if ($kv.ContainsKey("outcome")) { $kv["outcome"] } else { "unknown" }
                detail    = if ($kv.ContainsKey("detail")) { $kv["detail"] } else { "none" }
            }
        }
        "resolve_outcome" {
            $resolveOutcomes += [pscustomobject]@{
                source    = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                path      = if ($kv.ContainsKey("path")) { $kv["path"] } else { "unknown" }
                resolveMs = if ($kv.ContainsKey("resolveMs")) { [double]$kv["resolveMs"] } else { -1 }
                retries   = if ($kv.ContainsKey("retries")) { [int]$kv["retries"] } else { 0 }
                fallback  = if ($kv.ContainsKey("fallback")) { $kv["fallback"] -eq "true" } else { $false }
                outcome   = if ($kv.ContainsKey("outcome")) { $kv["outcome"] } else { "unknown" }
            }
        }
        "seek_perf" {
            if ($kv.ContainsKey("seekMs")) {
                $seekSamples += [pscustomobject]@{
                    source     = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                    seekMs     = [double]$kv["seekMs"]
                    jumpMs     = if ($kv.ContainsKey("jumpMs")) { [double]$kv["jumpMs"] } else { 0 }
                    urlRefresh = if ($kv.ContainsKey("urlRefresh")) { $kv["urlRefresh"] -eq "true" } else { $false }
                    outcome    = if ($kv.ContainsKey("outcome")) { $kv["outcome"] } else { "ok" }
                }
            }
        }
        "first_frame_rendered" {
            if ($kv.ContainsKey("appCreateToFirstFrameMs") -and [int]$kv["appCreateToFirstFrameMs"] -ge 0) {
                $firstFrameValues += [double]$kv["appCreateToFirstFrameMs"]
            }
        }
        "ttfa_first_audio" {
            if ($kv.ContainsKey("ttfaMs")) {
                $ttfaVal = [double]$kv["ttfaMs"]
                $preVal = if ($kv.ContainsKey("preIntentMs")) { [double]$kv["preIntentMs"] } else { 0 }
                $clickVal = if ($kv.ContainsKey("clickToAudioMs")) { [double]$kv["clickToAudioMs"] } else { $ttfaVal + $preVal }
                $ttfaSamples += [pscustomobject]@{
                    source           = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                    path             = if ($kv.ContainsKey("path")) { $kv["path"] } else { "unknown" }
                    ttfaMs           = $ttfaVal
                    clickToAudioMs   = $clickVal
                    preIntentMs      = $preVal
                    retries          = if ($kv.ContainsKey("retries")) { [int]$kv["retries"] } else { 0 }
                    resolveMs        = if ($kv.ContainsKey("resolveMs")) { [double]$kv["resolveMs"] } else { -1 }
                    mainDispatchMs   = if ($kv.ContainsKey("mainDispatchMs")) { [double]$kv["mainDispatchMs"] } else { -1 }
                    prepareCallMs    = if ($kv.ContainsKey("prepareCallMs")) { [double]$kv["prepareCallMs"] } else { -1 }
                    prepareToReadyMs = if ($kv.ContainsKey("prepareToReadyMs")) { [double]$kv["prepareToReadyMs"] } else { -1 }
                    prepareToAudioMs = if ($kv.ContainsKey("prepareToAudioMs")) { [double]$kv["prepareToAudioMs"] } else { -1 }
                }
            }
        }
        "ttfa_audio_advanced" {
            if ($kv.ContainsKey("totalToAdvanceMs")) {
                $totVal = [double]$kv["totalToAdvanceMs"]
                $preVal = if ($kv.ContainsKey("preIntentMs")) { [double]$kv["preIntentMs"] } else { 0 }
                $clickAdv = if ($kv.ContainsKey("clickToAdvanceMs")) { [double]$kv["clickToAdvanceMs"] } else { $totVal + $preVal }
                $ttfaAdvanceSamples += [pscustomobject]@{
                    source             = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                    path               = if ($kv.ContainsKey("path")) { $kv["path"] } else { "unknown" }
                    totalToAdvanceMs   = $totVal
                    clickToAdvanceMs   = $clickAdv
                    playingToAdvanceMs = if ($kv.ContainsKey("playingToAdvanceMs")) { [double]$kv["playingToAdvanceMs"] } else { -1 }
                }
            }
        }
        "playback_rebuffer_end" {
            if ($kv.ContainsKey("durationMs")) { $rebufferDurations += [double]$kv["durationMs"] }
        }
        "playback_error" {
            $errorLines += $line.Trim()
        }
        "pause_position_sync" {
            if ($kv.ContainsKey("driftMs")) { $pauseDrifts += [double]$kv["driftMs"] }
        }
        "playlist_open" {
            if ($kv.ContainsKey("totalMs")) { $playlistOpenValues += [double]$kv["totalMs"] }
        }
        "prefetch" { $latestPrefetch = $kv }
        "cache_lookup" {
            if ($kv["cache"] -eq "bili_partition") { $latestPartitionCache = $kv }
            if ($kv["cache"] -eq "cover_color") { $latestCoverColorCache = $kv }
        }
        "trim_memory" { $latestTrim = $kv }
    }
}

$latestOffloadLine = ($neriPowerLines | Where-Object { $_ -match 'StateChanged:' } | Select-Object -Last 1)
if (-not $latestOffloadLine) { $latestOffloadLine = "无 NeriPower 记录" }

$meta = [ordered]@{
    label = $Label
    capturedAt = $now.ToString("o")
    deviceSerial = $DeviceSerial
    deviceModel = $model
    androidRelease = $androidVer
    sdkInt = $sdkInt
    packageName = $PackageName
    versionName = $versionName
    versionCode = $versionCode
    movPerfProperty = $movPerfProp
    coldStartRunsMs = $coldStartTotals
    searchSampleCount = $searchSamples.Count
    resolveOutcomeCount = $resolveOutcomes.Count
    ttfaSampleCount = $ttfaSamples.Count
    seekSampleCount = $seekSamples.Count
    rebufferCount = $rebufferDurations.Count
    playbackErrorCount = $errorLines.Count
    totalPssKb = $totalPssKb
}
$meta | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $outputDir "meta.json") -Encoding UTF8

# 5. 生成 P0-P4 汇总报告
$searchAvailSummary = if ($searchSamples.Count -gt 0) {
    $groups = $searchSamples | Group-Object -Property source
    $lines = foreach ($g in $groups) {
        $n = $g.Count
        $ok = @($g.Group | Where-Object { $_.outcome -eq "ok" -or $_.outcome -eq "empty" }).Count
        $rl = @($g.Group | Where-Object { $_.outcome -eq "rate_limited" -or $_.outcome -eq "cooldown" }).Count
        $to = @($g.Group | Where-Object { $_.outcome -eq "timeout" }).Count
        $err = $n - $ok - $rl - $to
        $pct = [math]::Round(($ok * 100.0) / $n, 1)
        "  - **$($g.Name)** ($n 次): 可用 **$ok/$n (${pct}%)** | 风控/冷却=$rl, 超时=$to, 其他错误=$err"
    }
    "`r`n" + ($lines -join "`r`n")
} else { "暂无数据" }

$searchLatencySummary = if ($searchSamples.Count -gt 0) {
    $groups = $searchSamples | Where-Object { $_.outcome -eq "ok" -or $_.outcome -eq "empty" } | Group-Object -Property @{ Expression = { "$($_.mode)/$($_.source)" } }
    if ($groups.Count -gt 0) {
        $lines = foreach ($g in $groups) {
            $ttfrVals = @($g.Group | Where-Object { $_.ttfrMs -ge 0 } | ForEach-Object { $_.ttfrMs })
            $fullVals = @($g.Group | Where-Object { $_.fullMs -ge 0 } | ForEach-Object { $_.fullMs })
            $catVals = @($g.Group | Where-Object { $_.catalogMs -ge 0 } | ForEach-Object { $_.catalogMs })
            $ttfrStr = Format-LatencyStats $ttfrVals 1500
            $fullStr = Format-LatencyStats $fullVals 2500
            $catStr = if ($catVals.Count -gt 0) { "$(Get-Percentile $catVals 50) ms" } else { "-" }
            "  - **$($g.Name)** ($($g.Count) 次):`r`n    - 首条可点播 TTFR: $ttfrStr`r`n    - 全量/扩展完成: $fullStr | catalogP50=$catStr"
        }
        "`r`n" + ($lines -join "`r`n")
    } else { "无成功搜索样本" }
} else { "暂无数据" }

$resolveStabilitySummary = if ($resolveOutcomes.Count -gt 0) {
    $groups = $resolveOutcomes | Group-Object -Property source
    $lines = foreach ($g in $groups) {
        $n = $g.Count
        $firstOk = @($g.Group | Where-Object { $_.outcome -eq "ok" }).Count
        $retryOk = @($g.Group | Where-Object { $_.outcome -eq "retry_ok" }).Count
        $fb = @($g.Group | Where-Object { $_.fallback }).Count
        $fail = @($g.Group | Where-Object { $_.outcome -eq "failed" }).Count
        $firstPct = [math]::Round(($firstOk * 100.0) / $n, 1)
        "  - **$($g.Name)** ($n 次): 首次直成 **$firstOk/$n (${firstPct}%)** | 重试救回=$retryOk, 缓存回退=$fb, 最终失败=$fail"
    }
    "`r`n" + ($lines -join "`r`n")
} else { "暂无数据（仅在线解析会触发）" }

$ttfaSummary = if ($ttfaSamples.Count -gt 0) {
    $groups = $ttfaSamples | Group-Object -Property @{ Expression = { "$($_.source)/$($_.path)" } }
    $groupLines = foreach ($g in $groups) {
        $clickVals = @($g.Group | ForEach-Object { $_.clickToAudioMs })
        $preVals = @($g.Group | ForEach-Object { $_.preIntentMs })
        $resVals = @($g.Group | Where-Object { $_.resolveMs -ge 0 } | ForEach-Object { $_.resolveMs })
        $mdVals = @($g.Group | Where-Object { $_.mainDispatchMs -ge 0 } | ForEach-Object { $_.mainDispatchMs })
        $paVals = @($g.Group | Where-Object { $_.prepareToAudioMs -ge 0 } | ForEach-Object { $_.prepareToAudioMs })
        $preP50 = if ($preVals.Count -gt 0) { "$(Get-Percentile $preVals 50) ms" } else { "0 ms" }
        $resP50 = if ($resVals.Count -gt 0) { "$(Get-Percentile $resVals 50) ms" } else { "-" }
        $mdP50 = if ($mdVals.Count -gt 0) { "$(Get-Percentile $mdVals 50) ms" } else { "-" }
        $paP50 = if ($paVals.Count -gt 0) { "$(Get-Percentile $paVals 50) ms" } else { "-" }
        "  - **$($g.Name)** ($($g.Count) 次): $(Format-LatencyStats $clickVals 2000)`r`n    - 分段 P50: click→intent=${preP50}, resolve=${resP50}, mainDispatch=${mdP50}, prepare→playing=${paP50}"
    }
    "`r`n" + ($groupLines -join "`r`n")
} else { "暂无数据（请先执行 `-Action enable` 并实际点播/切歌）" }

$ttfaAdvanceSummary = if ($ttfaAdvanceSamples.Count -gt 0) {
    $advGroups = $ttfaAdvanceSamples | Group-Object -Property @{ Expression = { "$($_.source)/$($_.path)" } }
    $advLines = foreach ($g in $advGroups) {
        $vals = @($g.Group | ForEach-Object { $_.clickToAdvanceMs })
        $p2a = @($g.Group | Where-Object { $_.playingToAdvanceMs -ge 0 } | ForEach-Object { $_.playingToAdvanceMs })
        $p2aStr = if ($p2a.Count -gt 0) { "$(Get-Percentile $p2a 50) ms" } else { "-" }
        "  - **$($g.Name)** ($($g.Count) 次): $(Format-LatencyStats $vals 2500) | playing→advance P50=${p2aStr}"
    }
    "`r`n" + ($advLines -join "`r`n")
} else { "暂无数据" }

$seekSummary = if ($seekSamples.Count -gt 0) {
    $groups = $seekSamples | Group-Object -Property source
    $lines = foreach ($g in $groups) {
        $vals = @($g.Group | ForEach-Object { $_.seekMs })
        $refreshes = @($g.Group | Where-Object { $_.urlRefresh }).Count
        "  - **$($g.Name)** ($($g.Count) 次, urlRefresh=$refreshes): $(Format-LatencyStats $vals 1500)"
    }
    "`r`n" + ($lines -join "`r`n")
} else { "暂无数据" }

$coldStartSummary = if ($coldStartTotals.Count -gt 0) {
    $med = Get-Percentile ($coldStartTotals | ForEach-Object { [double]$_ }) 50
    $max = ($coldStartTotals | Measure-Object -Maximum).Maximum
    "$($coldStartTotals.Count) 轮：[$(($coldStartTotals -join ', '))] ms，P50 **${med} ms**，Max **${max} ms**"
} else { "未执行（可传 `-ColdStartRuns 5` 主动采集）" }

$playlistSummary = if ($playlistOpenValues.Count -gt 0) {
    Format-LatencyStats $playlistOpenValues 500
} else { "暂无数据" }

$rebufferSummary = if ($rebufferDurations.Count -gt 0) {
    $sum = ($rebufferDurations | Measure-Object -Sum).Sum
    "**$($rebufferDurations.Count) 次**，累计 **${sum} ms**"
} else { "0 次" }

$pauseDriftSummary = if ($pauseDrifts.Count -gt 0) {
    $max = ($pauseDrifts | Measure-Object -Maximum).Maximum
    "$($pauseDrifts.Count) 次，最大同步差值 **${max} ms**"
} else { "暂无数据" }

$prefetchSummary = if ($latestPrefetch) {
    $pending = if ($latestPrefetch.ContainsKey("pending")) { $latestPrefetch["pending"] } else { "?" }
    $settledRate = if ($latestPrefetch.ContainsKey("settledHitRatePct")) { $latestPrefetch["settledHitRatePct"] } else { $latestPrefetch["hitRatePct"] }
    $overallRate = if ($latestPrefetch.ContainsKey("overallHitRatePct")) { $latestPrefetch["overallHitRatePct"] } else { "?" }
    $wastedBytes = if ($latestPrefetch.ContainsKey("wastedBytes")) { $latestPrefetch["wastedBytes"] } else { "?" }
    "完成 $($latestPrefetch['completed']) / 命中 $($latestPrefetch['consumed']) / 浪费 $($latestPrefetch['wasted']) / 待结算 $pending，已结算命中率 **${settledRate}%**，总体命中率 **${overallRate}%**，总预取 $($latestPrefetch['totalBytes']) B（消费 $($latestPrefetch['consumedBytes']) B / 浪费 ${wastedBytes} B）"
} else { "暂无数据" }

$partitionCacheSummary = if ($latestPartitionCache) {
    "命中 $($latestPartitionCache['hits']) / 未命中 $($latestPartitionCache['misses'])（**$($latestPartitionCache['hitRatePct'])%**）"
} else { "暂无数据" }

$coverColorSummary = if ($latestCoverColorCache) {
    "命中 $($latestCoverColorCache['hits']) / 未命中 $($latestCoverColorCache['misses'])（**$($latestCoverColorCache['hitRatePct'])%**）"
} else { "暂无数据" }

$trimSummary = if ($latestTrim) {
    "共触发 $($latestTrim['totalTrimEvents']) 次，其中清空图/取色缓存 $($latestTrim['totalImageClears']) 次（最近 level=$($latestTrim['level'])）"
} else { "0 次" }

$bt = [char]96
$coldStartArtifactLine = if ($ColdStartRuns -gt 0) { "- ${bt}coldstart-runs.txt${bt}" } else { "" }
$firstFrameLine = if ($firstFrameValues.Count -gt 0) { "$(($firstFrameValues -join ', ')) ms" } else { "暂无数据" }
$fence = "$bt$bt$bt"

$report = @"
# Mov. Android 真机性能基线报告（$Label）

- **采集时间**：$($now.ToString('yyyy-MM-dd HH:mm:ss'))
- **设备**：$DeviceSerial / $model（Android $androidVer / SDK $sdkInt）
- **应用**：${bt}${PackageName}${bt}（$versionName / $versionCode）
- **MovPerf 开关**：${bt}log.tag.MovPerf=${movPerfProp}${bt}

---

## P0. 核心链路可用性与稳定性（硬底线）

- **搜索可用率与风控统计**：$searchAvailSummary
- **在线解析首次成功率与重试/回退**：$resolveStabilitySummary
- **中途卡顿（Rebuffer）**：$rebufferSummary
- **播放器报错次数**：$($errorLines.Count) 次
- **暂停位置同步记录（${bt}pause_position_sync${bt}）**：$pauseDriftSummary

## P1. 核心听歌响应速度与尾延迟（第一体感）

- **搜索速度（TTFR 首条可点播 & 全量/扩展完成）**：$searchLatencySummary
- **端到端点击→出声 TTFA（click → isPlaying，含点击前查分 P）**：$ttfaSummary
- **端到端点击→音频真实推进（click → audio progress advanced）**：$ttfaAdvanceSummary
- **Seek 拖动到恢复就绪耗时**：$seekSummary

## P2. 外围交互流畅度与冷启动

- **冷启动 TTID（${bt}am start -W${bt}）**：$coldStartSummary
- **进程内 ${bt}appCreate -> firstFrame${bt}**：$firstFrameLine
- **打开本地歌单首屏数据就绪**：$playlistSummary
- **渲染帧率（${bt}dumpsys gfxinfo${bt}）**：
  - Total frames: ${bt}${totalFrames}${bt}
  - Janky frames: ${bt}${jankyFrames}${bt}
  - Frame percentiles: P50 ${bt}${p50}${bt} | P90 ${bt}${p90}${bt} | P95 ${bt}${p95}${bt} | P99 ${bt}${p99}${bt}
  - Breakdown: Missed Vsync ${bt}${missedVsync}${bt} | Slow UI ${bt}${slowUiThread}${bt} | Slow Bitmap ${bt}${slowBitmapUploads}${bt} | Slow Draw ${bt}${slowDrawCommands}${bt}

## P3. 资源与长听防回归护栏

- **当前进程内存（${bt}dumpsys meminfo${bt}）**：TOTAL PSS **$totalPssMb**（Native ${bt}${nativeHeapMb}${bt} / Dalvik ${bt}${dalvikHeapMb}${bt}）
- **${bt}onTrimMemory${bt} 记录**：$trimSummary
- **封面取色缓存命中率**：$coverColorSummary
- **最新 ${bt}NeriPower${bt} 状态**：
  ${bt}${latestOffloadLine}${bt}
- **下一首预取真实有效率**：$prefetchSummary
- **B 站分区缓存命中率**：$partitionCacheSummary
- **私有目录与数据库占用**：
${fence}text
$storageInfo
${fence}

---

## 原始文件清单

- ${bt}meta.json${bt}
- ${bt}dumpsys-gfxinfo.txt${bt}
- ${bt}dumpsys-meminfo.txt${bt}
- ${bt}logcat-movperf.txt${bt}
- ${bt}logcat-neripower.txt${bt}
- ${bt}storage-info.txt${bt}
$coldStartArtifactLine
"@

$summaryPath = Join-Path $outputDir "summary.md"
Set-Content -LiteralPath $summaryPath -Value $report -Encoding UTF8

Write-Host "==> 采集完成！汇总报告: $summaryPath" -ForegroundColor Green
Write-Host ""
Write-Host $report
