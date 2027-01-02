# Mov. Android 性能优化优先级、冲突矩阵与实测门禁

> 适用范围：Mov. Android 端性能、资源、稳定性与底层链路优化。  
> 任何新一轮 Android 性能排查或改动，**一律以本文档与当前源码、真机实测数据为准**；旧审计文档仅作背景线索，不得作为决策依据。

---

## 一、优先级总排序（5 级：P0–P4，高优一票否决低优）

> 核心思路：围绕听众最根本的主路径 **「搜得到 → 点得响 → 播得稳 → 拖得动」** 排序；P0/P1 是主动优化主战场，P2 是外围流畅体感，P3/P4 是防回归护栏。

| 排名 | 优化维度 | 核心关注指标（必须可采集、可对照） | 决策原则 |
| :---: | :--- | :--- | :--- |
| **P0** | **核心链路可用性与稳定性**<br>（搜得到、点得响、播不断、不丢数据） | • **起播成功率**：首次直接成功 / 经重试或换候选成功 / 最终失败（分音源）<br>• **搜索可用率**：各源成功率、超时率、B 站 `-412`/冷却触发率、聚合至少一源可用率<br>• **播放连续性与状态正确性**：长听中途 Rebuffer 次数与时长、播放器报错次数、Seek 成功率、分 P/切歌不错播、锁屏暂停进度准确、不丢用户数据与授权边界 | **不可违背的硬底线**。任何性能、内存或省电改动都不得推高失败率、重试/回退率、卡死、错播或断播率。 |
| **P1** | **核心听歌响应速度与尾延迟稳定**<br>（搜得快、点得响、拖得动、不抽风） | • **搜索速度**：**TTFR（首条可点播结果出现）** + 全量/扩展补齐耗时（拆：词典就绪 / 首词网络 RTT / 扩展词增量 / 排序渲染）<br>• **全链路起播 TTFA**：从**手指点击那一刻**到**真正有音频推进出声**（按 `音源 × 路径[本地/离线缓存/预取/在线]` 拆 4 段：`点下→进播放器(含查分P)` / `拿流直链(含重试与回退)` / `prepare→ready/playing` / `playing→真实推进`）<br>• **Seek 恢复出声耗时**（重点看 ≥45 分钟长录音与 YouTube/fMP4）<br>• **稳定性分布**：全部延迟必须同时看 **P50 + P95 + P99 + 慢样本占比（>2s）**，不只看中位数 | **第一体感主战场**。权重明确高于冷启动、内存账面数字与包体；不仅压中位数，更要砍掉“十次里两次卡 3–5 秒”的 P95 尾延迟。 |
| **P2** | **外围交互流畅度与冷启动** | • 冷启动 TTID（`am start -W`）与 `appCreate → firstFrame`<br>• 打开大歌单首屏就绪、列表滑动与三屏切换掉帧（`dumpsys gfxinfo`）、切后台回前台不闪屏 | 保持日常操作顺滑；延后启动任务时不得把首次搜歌或首次点歌拖慢。 |
| **P3** | **资源与长听防回归护栏**<br>（后台内存 / 熄屏功耗 / 网络与磁盘缓存边界） | • 前后台 `dumpsys meminfo` PSS（防国产 ROM 杀进程、长会话无泄漏）<br>• 熄屏 `mAh/h`、Audio Offload 命中率、CPU/WakeLock、暂停后接近 0 唤醒<br>• 预取真实有效率、重复请求率、各本地 DB/缓存有界淘汰 | **防回归红线，不倒退即可**。绝不为了压账面内存/流量去砍有效预取或长音频缓冲，反过来伤害 P0/P1。 |
| **P4** | **APK 安装包体积 & 纯工程清理** | • 安装包体积、零副作用死代码清理 | 最低优先级。不得为了省几 MB 包体牺牲离线古典曲库、音质、冷启动 `mmap` 或冒任何 P0–P3 回归风险。 |

---

## 二、常见跨维度冲突矩阵（出方案前必须先核对）

| 冲突双方 | 代码中的典型位置 | 默认裁决 |
| :--- | :--- | :--- |
| **搜索首屏速度 ↔ 多语言扩展词召回完整度** | `ExploreViewModel.kt`（`fetchBilibiliSearchPage` / 聚合搜索）、`ClassicalAggregateSearchResults.kt` | **首词即出、扩展词后台增量合并**。原词返回后立刻展示首批可点播结果，扩展词在后台继续错峰拉取并合入；不得为了等齐 3 条串行扩展词或慢源让首屏白等。 |
| **起播速度 ↔ 抗抖动/长听不断播** | `AudioLoadControlFactory.kt`（30–90s 前向 + 60s 回退缓冲）、`PlayerManagerGenericUrlPrefetch.kt` | 保住 `minBufferMs=30s / maxBufferMs=90s` 与 `bufferForPlaybackAfterRebufferMs=3000ms` 护住抗抖动；仅在实测证明不推高 rebuffer 率时微调首播门槛或预热。 |
| **单源容错重试 ↔ P95 尾延迟** | `PlayerManagerUrlExtensions.kt`、`SongUrlResolutionRetry.kt`、`YouTubeMusicPlaybackRepository.kt` | 必须记录每次重试与候选回退耗时；给无效错误快速短路、对慢/失效客户端快速故障转移，避免单次死等把 P95 拉爆。 |
| **点击响应 ↔ B 站分 P 元信息查询** | `ExploreScreen.kt`、`BiliSongResolver.kt`、`BiliClient.kt` | 点击搜索结果时把 `clickElapsedMs` 透传进 `MovPerf` 纳入端到端 TTFA；查到的 `VideoBasicInfo`/CID 必须复用到解析链路，禁止同一首曲子连续查两次详情。 |
| **流畅/防闪屏 ↔ 后台内存** | `NeriPlayerApplication.onTrimMemory`、`ClassicalPlaybackPager`、`AppImageLoaderInitializer` | `UI_HIDDEN` 不清图缓存与取色缓存；仅系统真内存吃紧（`BACKGROUND` / `RUNNING_LOW` / `CRITICAL`）时清理。 |
| **熄屏省电 ↔ 播放稳定/状态准确** | `PlaybackAudioOffloadPolicy`、`PlaybackProgressUpdatePolicy` | 稳定优先：高通/本地/网易云不强走易卡死的 Offload；熄屏停轮询必须保证暂停/接力仍同步真实进度。 |
| **音效/倍速 ↔ Offload 省电** | `PlaybackAudioOffloadPolicy`、`MovAudioEffectsProcessor` | 启用音效/倍速时自动走 PCM；关闭音效时必须真正旁路，恢复 DSP 直通。 |

---

## 三、Theo 式数据驱动闭环 + 三档实测门禁

按冲突级别分三档：

1. **A 档：零冲突的帕累托改进（单测/编译验证直接落）**
   - 机制上不可能伤害其他维度（如复用已拉取的分 P 详情、无版权短路、请求序号防竞态、`O(n) → O(1)` 查表）。
   - 写清“无对立指标受影响”并跑过相关单元测试即可。

2. **B 档：局部权衡改动（先测“受益项 + 对立项”一对真机数据，再给方案）**
   - 改一处会牵动另 1～2 项指标（如搜索渐进合入、缓存策略、预取阈值、起播缓冲微调、启动延后时机）。
   - 必须用 `MovPerf` + `tools/android-perf-baseline.ps1` 抓真实 Before/After，显式对比 **P0（成功率/重试/回退/rebuffer）+ P1（P50/P95）**，伤及更高优先级直接否决。

3. **C 档：触碰核心底层链路的架构级改动（必须跑全套真机 Before/After 闭环）**
   - 触发范围：搜索主链路、音频管线/Offload、LoadControl 缓冲、URL 解析与回退链、后台进度循环/心跳/WakeLock、冷启动主链路、磁盘缓存淘汰策略。
   - 必须测齐并落盘对照：
     - **P0 稳定性**：搜索成功率/风控率、起播首次成功率/重试率/候选回退率、Seek 成功率、长播 rebuffer / error / pauseDrift
     - **P1 核心速度与尾延迟**：搜索 TTFR & 全量完成（P50/P95）、分音源/路径端到端 TTFA 分段（P50/P95/>2s 占比）、Seek 恢复耗时
     - **P2 交互与冷启**：冷启动 TTID + 大歌单打开 + `dumpsys gfxinfo` 掉帧
     - **P3 资源护栏**：前后台 `dumpsys meminfo` PSS + `tools/power-test.ps1` / `NeriPower` 确认 Offload 与唤醒未退化

---

## 四、真机埋点与基线抓取操作

Android 端内置零轮询、纯事件驱动、默认关闭的 `MovPerf` 诊断埋点（[MovPerfDiagnostics.kt](../app/src/main/java/moe/ouom/neriplayer/core/classical/MovPerfDiagnostics.kt)），**Release 包无需重编或 Root 即可通过 ADB 属性动态开关**：

```powershell
# 1. 开启真机 MovPerf 细粒度埋点（跨重启生效，平时默认关闭、零开销）
.\tools\android-perf-baseline.ps1 -Action enable -ClearLogs

# 2. 跑一轮真实核心路径（多音源搜索、搜索点击起播、歌单切歌、长曲目 Seek、大歌单、锁屏暂停）后采集全维度报告
.\tools\android-perf-baseline.ps1 -Action capture -Label baseline-v1 -ColdStartRuns 5

# 3. 测完关闭埋点，恢复默认零日志状态
.\tools\android-perf-baseline.ps1 -Action disable
```

熄屏长听功耗对比继续使用 `.\tools\power-test.ps1`。所有原始快照与汇总报告默认输出到 `perf-results/`（忽略不入库）。
