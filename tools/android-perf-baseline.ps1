<#
.SYNOPSIS
    Mov. Android 多维度真机性能基线抓取与 MovPerf 埋点控制脚本（Theo 式数据驱动闭环）
.DESCRIPTION
    配合 MovPerfDiagnostics（Logcat 标签 MovPerf）与 LowPowerDiagnostics（NeriPower），
    一键开关真机埋点并采集：稳定性、TTFA/流畅度（gfxinfo）、前后台内存（meminfo）、
    冷启动耗时（TTID）、预取/缓存命中率、磁盘占用与 Offload 状态。
.EXAMPLE
    .\tools\android-perf-baseline.ps1 -Action enable -ClearLogs
    .\tools\android-perf-baseline.ps1 -Action capture -Label before-change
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
    [switch]$ClearLogs
)

$ErrorActionPreference = "Stop"

# 1. 查找 adb
$adb = "adb"
if (Get-Command adb -ErrorAction SilentlyContinue) {
    $adb = (Get-Command adb).Source
} elseif (Test-Path "D:\Android\Sdk\platform-tools\adb.exe") {
    $adb = "D:\Android\Sdk\platform-tools\adb.exe"
}

$devices = & $adb devices | Select-String -Pattern "\bdevice$"
if (-not $devices) {
    Write-Error "未检测到已连接的 Android 设备，请检查 USB/无线 ADB 连接与授权。"
    exit 1
}

function Invoke-AdbRaw([string[]]$Arguments) {
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $out = & $adb @Arguments 2>&1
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

function Get-Median([double[]]$Values) {
    if ($null -eq $Values -or $Values.Count -eq 0) { return $null }
    $sorted = @($Values | Sort-Object)
    $n = $sorted.Count
    if ($n % 2 -eq 1) {
        return [math]::Round([double]$sorted[[int]($n / 2)], 1)
    }
    return [math]::Round(([double]$sorted[($n / 2) - 1] + [double]$sorted[$n / 2]) / 2.0, 1)
}

function Parse-KvFields([string]$Line) {
    $map = @{}
    foreach ($m in [regex]::Matches($Line, '([A-Za-z0-9_]+)=([^\s]+)')) {
        $map[$m.Groups[1].Value] = $m.Groups[2].Value
    }
    return $map
}

if ($Action -eq "enable") {
    & $adb shell setprop log.tag.MovPerf DEBUG | Out-Null
    if ($ClearLogs) {
        & $adb logcat -c | Out-Null
        & $adb shell dumpsys gfxinfo $PackageName reset 2>$null | Out-Null
    }
    $cur = Get-Prop "log.tag.MovPerf"
    Write-Host "==> MovPerf 埋点已开启 (log.tag.MovPerf=$cur)" -ForegroundColor Green
    if ($ClearLogs) {
        Write-Host "==> 已清空 logcat 与 gfxinfo 计数器。" -ForegroundColor Cyan
    }
    Write-Host "提示：请先完全重开一次 Mov. 让冷启及新会话进入采集，日常使用后运行 capture 即可。" -ForegroundColor Yellow
    exit 0
}

if ($Action -eq "disable") {
    & $adb shell setprop log.tag.MovPerf INFO | Out-Null
    $cur = Get-Prop "log.tag.MovPerf"
    Write-Host "==> MovPerf 埋点已关闭 (log.tag.MovPerf=$cur)" -ForegroundColor Green
    exit 0
}

$model = Get-Prop "ro.product.model"
$androidVer = Get-Prop "ro.build.version.release"
$sdkInt = Get-Prop "ro.build.version.sdk"
$movPerfProp = Get-Prop "log.tag.MovPerf"
$pkgDump = (& $adb shell dumpsys package $PackageName 2>$null | Out-String)
$versionName = if ($pkgDump -match 'versionName=([^\r\n]+)') { $Matches[1].Trim() } else { "unknown" }
$versionCode = if ($pkgDump -match 'versionCode=(\d+)') { $Matches[1].Trim() } else { "unknown" }

if ($Action -eq "status") {
    Write-Host "Device      : $model (Android $androidVer / SDK $sdkInt)" -ForegroundColor Cyan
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

Write-Host "==> 正在抓取真机多维基线 -> $outputDir" -ForegroundColor Cyan

# 1. 抓取当前活跃会话的 gfxinfo / meminfo / logcat（先于冷启重测，避免破坏当前会话现场）
$gfxRaw = (Invoke-AdbRaw @("shell", "dumpsys", "gfxinfo", $PackageName)).Text
Set-Content -LiteralPath (Join-Path $outputDir "dumpsys-gfxinfo.txt") -Value $gfxRaw -Encoding UTF8

$memRaw = (Invoke-AdbRaw @("shell", "dumpsys", "meminfo", $PackageName)).Text
Set-Content -LiteralPath (Join-Path $outputDir "dumpsys-meminfo.txt") -Value $memRaw -Encoding UTF8

$movPerfLines = (Invoke-AdbRaw @("logcat", "-d", "-v", "time", "-s", "MovPerf:D")).Lines
Set-Content -LiteralPath (Join-Path $outputDir "logcat-movperf.txt") -Value ($movPerfLines -join "`r`n") -Encoding UTF8

$neriPowerLines = (Invoke-AdbRaw @("logcat", "-d", "-v", "time", "-s", "NeriPower:I")).Lines
Set-Content -LiteralPath (Join-Path $outputDir "logcat-neripower.txt") -Value ($neriPowerLines -join "`r`n") -Encoding UTF8

# 2. 尝试采集私有目录数据库与缓存大小（Debug 包可直接 run-as；Release 包优雅降级）
$storageInfo = ""
$runAsRes = Invoke-AdbRaw @("shell", "run-as $PackageName sh -c 'du -sk databases no_backup cache files 2>/dev/null; ls -la databases no_backup 2>/dev/null'")
if ($runAsRes.ExitCode -eq 0 -and -not ($runAsRes.Text -match 'not debuggable|Permission denied|unknown package')) {
    $storageInfo = $runAsRes.Text.Trim()
} else {
    $storageInfo = "Release 构建无法使用 adb run-as 读取私有目录；如需查看 classical_cache.db 精确体积，请使用 Debug 包或应用内存储分析页。"
}
Set-Content -LiteralPath (Join-Path $outputDir "storage-info.txt") -Value $storageInfo -Encoding UTF8

# 3. 可选：多轮冷启动 TTID 测量
$coldStartTotals = @()
$coldStartRawLines = @()
if ($ColdStartRuns -gt 0) {
    Write-Host "==> 正在执行 $ColdStartRuns 轮冷启动 TTID 测试..." -ForegroundColor Yellow
    for ($i = 1; $i -le $ColdStartRuns; $i++) {
        & $adb shell am force-stop $PackageName | Out-Null
        Start-Sleep -Milliseconds 900
        $res = (& $adb shell am start -W -n "$PackageName/$MainActivity" 2>&1 | Out-String)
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
# 4a. gfxinfo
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

# 4b. meminfo
$totalPssKb = if ($memRaw -match 'TOTAL PSS:\s*(\d+)') { [int]$Matches[1] } elseif ($memRaw -match 'TOTAL\s+(\d+)\s+') { [int]$Matches[1] } else { -1 }
$nativeHeapKb = if ($memRaw -match 'Native Heap\s+(\d+)') { [int]$Matches[1] } else { -1 }
$dalvikHeapKb = if ($memRaw -match 'Dalvik Heap\s+(\d+)') { [int]$Matches[1] } else { -1 }
$totalPssMb = if ($totalPssKb -ge 0) { "{0:N1} MB" -f ($totalPssKb / 1024.0) } else { "进程未运行" }
$nativeHeapMb = if ($nativeHeapKb -ge 0) { "{0:N1} MB" -f ($nativeHeapKb / 1024.0) } else { "N/A" }
$dalvikHeapMb = if ($dalvikHeapKb -ge 0) { "{0:N1} MB" -f ($dalvikHeapKb / 1024.0) } else { "N/A" }

# 4c. MovPerf 事件解析
$ttfaSamples = @()
$ttfaAdvanceSamples = @()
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
        "first_frame_rendered" {
            if ($kv.ContainsKey("appCreateToFirstFrameMs") -and [int]$kv["appCreateToFirstFrameMs"] -ge 0) {
                $firstFrameValues += [double]$kv["appCreateToFirstFrameMs"]
            }
        }
        "ttfa_first_audio" {
            if ($kv.ContainsKey("ttfaMs")) {
                $ttfaSamples += [pscustomobject]@{
                    source           = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                    path             = if ($kv.ContainsKey("path")) { $kv["path"] } else { "unknown" }
                    ttfaMs           = [double]$kv["ttfaMs"]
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
                $ttfaAdvanceSamples += [pscustomobject]@{
                    source            = if ($kv.ContainsKey("source")) { $kv["source"] } else { "unknown" }
                    path              = if ($kv.ContainsKey("path")) { $kv["path"] } else { "unknown" }
                    totalToAdvanceMs  = [double]$kv["totalToAdvanceMs"]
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
        "prefetch" {
            $latestPrefetch = $kv
        }
        "cache_lookup" {
            if ($kv["cache"] -eq "bili_partition") { $latestPartitionCache = $kv }
            if ($kv["cache"] -eq "cover_color") { $latestCoverColorCache = $kv }
        }
        "trim_memory" {
            $latestTrim = $kv
        }
    }
}

$latestOffloadLine = ($neriPowerLines | Where-Object { $_ -match 'StateChanged:' } | Select-Object -Last 1)
if (-not $latestOffloadLine) { $latestOffloadLine = "无 NeriPower 记录" }

$meta = [ordered]@{
    label = $Label
    capturedAt = $now.ToString("o")
    deviceModel = $model
    androidRelease = $androidVer
    sdkInt = $sdkInt
    packageName = $PackageName
    versionName = $versionName
    versionCode = $versionCode
    movPerfProperty = $movPerfProp
    coldStartRunsMs = $coldStartTotals
}
$meta | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $outputDir "meta.json") -Encoding UTF8

# 5. 生成 Markdown 汇总报告
$ttfaSummary = if ($ttfaSamples.Count -gt 0) {
    $groups = $ttfaSamples | Group-Object -Property @{ Expression = { "$($_.source)/$($_.path)" } }
    $groupLines = foreach ($g in $groups) {
        $vals = @($g.Group | ForEach-Object { $_.ttfaMs })
        $med = Get-Median $vals
        $max = ($vals | Measure-Object -Maximum).Maximum
        $resVals = @($g.Group | Where-Object { $_.resolveMs -ge 0 } | ForEach-Object { $_.resolveMs })
        $mdVals = @($g.Group | Where-Object { $_.mainDispatchMs -ge 0 } | ForEach-Object { $_.mainDispatchMs })
        $pcVals = @($g.Group | Where-Object { $_.prepareCallMs -ge 0 } | ForEach-Object { $_.prepareCallMs })
        $paVals = @($g.Group | Where-Object { $_.prepareToAudioMs -ge 0 } | ForEach-Object { $_.prepareToAudioMs })
        $resMed = if ($resVals.Count -gt 0) { "$(Get-Median $resVals) ms" } else { "-" }
        $mdMed = if ($mdVals.Count -gt 0) { "$(Get-Median $mdVals) ms" } else { "-" }
        $pcMed = if ($pcVals.Count -gt 0) { "$(Get-Median $pcVals) ms" } else { "-" }
        $paMed = if ($paVals.Count -gt 0) { "$(Get-Median $paVals) ms" } else { "-" }
        "  - **$($g.Name)** ($($g.Count) 次): 中位数 **${med} ms** (最慢 ${max} ms) | resolve=${resMed}, mainDispatch=${mdMed}, prepareCall=${pcMed}, prepareToAudio=${paMed}"
    }
    "`r`n" + ($groupLines -join "`r`n")
} else { "暂无数据（请先执行 `-Action enable` 并实际点播/切歌）" }

$ttfaAdvanceSummary = if ($ttfaAdvanceSamples.Count -gt 0) {
    $advGroups = $ttfaAdvanceSamples | Group-Object -Property @{ Expression = { "$($_.source)/$($_.path)" } }
    $advLines = foreach ($g in $advGroups) {
        $vals = @($g.Group | ForEach-Object { $_.totalToAdvanceMs })
        $med = Get-Median $vals
        $max = ($vals | Measure-Object -Maximum).Maximum
        "  - **$($g.Name)** ($($g.Count) 次): 实际推进中位数 **${med} ms** (最慢 ${max} ms)"
    }
    "`r`n" + ($advLines -join "`r`n")
} else { "暂无数据" }

$coldStartSummary = if ($coldStartTotals.Count -gt 0) {
    $med = Get-Median ($coldStartTotals | ForEach-Object { [double]$_ })
    $max = ($coldStartTotals | Measure-Object -Maximum).Maximum
    "$($coldStartTotals.Count) 轮：[$(($coldStartTotals -join ', '))] ms，中位数 **${med} ms**，最慢 **${max} ms**"
} else { "未执行（可传 `-ColdStartRuns 5` 主动采集）" }

$playlistSummary = if ($playlistOpenValues.Count -gt 0) {
    $med = Get-Median $playlistOpenValues
    $max = ($playlistOpenValues | Measure-Object -Maximum).Maximum
    "$($playlistOpenValues.Count) 次，中位数 **${med} ms**，最慢 **${max} ms**"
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
- **设备**：$model（Android $androidVer / SDK $sdkInt）
- **应用**：${bt}${PackageName}${bt}（$versionName / $versionCode）
- **MovPerf 开关**：${bt}log.tag.MovPerf=${movPerfProp}${bt}

---

## 1. 稳定性与状态正确性（优先级 #1）

- **中途卡顿（Rebuffer）**：$rebufferSummary
- **播放器报错次数**：$($errorLines.Count) 次
- **暂停位置同步记录（${bt}pause_position_sync${bt}）**：$pauseDriftSummary

## 2. 流畅度与响应速度（优先级 #2）

- **冷启动 TTID（${bt}am start -W${bt}）**：$coldStartSummary
- **进程内 ${bt}appCreate -> firstFrame${bt}**：$firstFrameLine
- **点歌/切歌 TTFA（按音源/路径分组，intent → isPlaying）**：$ttfaSummary
- **端到端实际推进（intent → audio progress advanced）**：$ttfaAdvanceSummary
- **打开本地歌单首屏数据就绪**：$playlistSummary
- **渲染帧率（${bt}dumpsys gfxinfo${bt}）**：
  - Total frames: ${bt}${totalFrames}${bt}
  - Janky frames: ${bt}${jankyFrames}${bt}
  - Frame percentiles: P50 ${bt}${p50}${bt} | P90 ${bt}${p90}${bt} | P95 ${bt}${p95}${bt} | P99 ${bt}${p99}${bt}
  - Breakdown: Missed Vsync ${bt}${missedVsync}${bt} | Slow UI ${bt}${slowUiThread}${bt} | Slow Bitmap ${bt}${slowBitmapUploads}${bt} | Slow Draw ${bt}${slowDrawCommands}${bt}

## 3. 内存与防闪屏权衡（优先级 #3）

- **当前进程内存（${bt}dumpsys meminfo${bt}）**：TOTAL PSS **$totalPssMb**（Native ${bt}${nativeHeapMb}${bt} / Dalvik ${bt}${dalvikHeapMb}${bt}）
- **${bt}onTrimMemory${bt} 记录**：$trimSummary
- **封面取色缓存命中率**：$coverColorSummary

## 4. 熄屏功耗与 Offload 状态（优先级 #4）

- **最新 ${bt}NeriPower${bt} 状态**：
  ${bt}${latestOffloadLine}${bt}
- 注：长听 60 分钟耗电对比请使用 ${bt}.\tools\power-test.ps1${bt}。

## 5. 网络预取与磁盘缓存边界（优先级 #5）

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
