# Mov. Android 性能优化优先级、冲突矩阵与实测门禁

> 适用范围：Mov. Android 端性能、资源、稳定性与底层链路优化。  
> 任何新一轮 Android 性能排查或改动，**一律以本文档与当前源码、真机实测数据为准**；旧审计文档仅作背景线索，不得作为决策依据。

---

## 一、优先级总排序（6 级，冲突时高优一票否决低优）

| 排名 | 优化维度 | 核心关注指标 | 决策原则 |
| :---: | :--- | :--- | :--- |
| **1** | **播放稳定性、数据与状态正确性** | 长听不断播、不错播、断网/换源可恢复、锁屏暂停进度准确、不丢用户数据与授权边界 | **不可违背的硬底线**。任何性能改动不得以增加卡死、错播、断播、状态错乱或静默越权为代价。 |
| **2** | **交互流畅度、响应速度与视觉连续性** | 点歌到真出声（TTFA）、冷启动（TTID）、滑动/三屏切换掉帧（`gfxinfo`）、切后台回前台不闪屏 | **日常第一体感**。优先保住点击响应、列表流畅与视觉连贯，不为了压账面内存或包体破坏回前台观感。 |
| **3** | **后台内存与防系统杀进程** | 前后台 PSS 内存、Native / SQLite / Bitmap 占用、长会话无泄漏 | 本质是**支撑第 1 项长听稳定性**（防止国产 ROM 后台杀进程），当前重点是守住不反弹、内存真吃紧时再释放缓存。 |
| **4** | **熄屏功耗与静置零唤醒** | 熄屏 `mAh/h`、Audio Offload 命中率、CPU 占比、WakeLock、暂停后接近 0 唤醒 | **护城河与防回归红线**。已有很高水位，不再以牺牲前 3 项为代价硬压；新改动不得破坏 Offload 或引入后台轮询。 |
| **5** | **网络请求效率、流量与磁盘缓存边界** | 重复请求率、预取与缓存真实命中率、各本地 DB/缓存是否有上限 | 磁盘缓存是拿空间换流畅与省射频唤醒，**不盲目追求“瘦身百分比”**；只要求有界、不无限泄漏、不做无收益的重复拉取。 |
| **6** | **APK 安装包体积 & 纯工程清理** | 安装包体积、零副作用死代码清理 | 最低优先级。不得为了省几 MB 包体牺牲离线古典曲库、音质、冷启动 `mmap` 或冒布局/功能回归风险。 |

---

## 二、常见跨维度冲突矩阵（出方案前必须先核对）

| 冲突双方 | 代码中的典型位置 | 默认裁决 |
| :--- | :--- | :--- |
| **流畅/防闪屏 ↔ 后台内存** | `NeriPlayerApplication.onTrimMemory`、`ClassicalPlaybackPager` 侧页预组合、`AppImageLoaderInitializer` 内存上限 | `UI_HIDDEN` 不清图缓存与取色缓存；仅系统真内存吃紧（`BACKGROUND` / `RUNNING_LOW` / `CRITICAL`）时清理。 |
| **熄屏省电 ↔ 播放稳定/状态准确** | `PlaybackAudioOffloadPolicy`、`PlaybackProgressUpdatePolicy` | 稳定优先：高通/本地/网易云不强走易卡死的 Offload；熄屏停轮询必须保证暂停/接力仍同步真实进度。 |
| **切歌秒出声/抗抖动 ↔ 内存/流量/唤醒** | `AudioLoadControlFactory`（30–90s 前向 + 60s 回退缓冲）、`PlayerManagerGenericUrlPrefetch`（下一首 URL + 1.5 MB） | 保留长音频缓冲；预取策略看真实命中率数据再调整，不拍脑袋加码或一刀切关闭。 |
| **冷启动速度 ↔ 首屏后首次操作速度** | `NeriPlayerApplication` / `AppContainer.launchAfterFirstFrame` | 延后非首屏初始化，但必须监控冷启后立刻打开大歌单/下载页的首次耗时。 |
| **运行速度 ↔ 安装包/磁盘占用** | `app/build.gradle.kts`（`dex`/`jniLibs` packaging）、随包 `catalog.db` | 保住 `jniLibs` 直接 `mmap` 与完整离线曲库，不以包体换运行退化。 |
| **音效/倍速 ↔ Offload 省电** | `PlaybackAudioOffloadPolicy`、`MovAudioEffectsProcessor` | 启用音效/倍速时自动走 PCM；关闭音效时必须真正旁路，恢复 DSP 直通。 |

---

## 三、Theo 式数据驱动闭环 + 三档实测门禁

不发宽泛的“找 10 倍优化”任务，也不对零副作用小修搞繁琐流程；按冲突级别分三档：

1. **A 档：零冲突的帕累托改进（单测/编译验证直接落）**
   - 机制上不可能伤害其他 5 个维度（如 `O(n) → O(1)` 查表、合并重复读盘、无版权短路、请求序号防竞态）。
   - 只需写清“无对立指标受影响”并补齐/运行相关单元测试即可。

2. **B 档：局部权衡改动（先测“受益项 + 对立项”一对真机数据，再给方案）**
   - 改一处会牵动另 1～2 项指标（如缓存策略、列表/Pager 渲染、预取阈值、启动延后时机）。
   - 出方案前必须先明确写出可能伤害的 1～2 个对立指标，用 `MovPerf` + `tools/android-perf-baseline.ps1` 抓真实基线；改后复测同指标，若伤及更高排名维度直接否决。

3. **C 档：触碰核心底层链路的架构级改动（必须跑全套 4 组真机 Before/After 闭环）**
   - 触发范围：音频管线 / Offload、LoadControl 缓冲、后台进度循环 / 心跳 / WakeLock、冷启动主链路、磁盘缓存淘汰策略。
   - 必须测齐并落盘对照：
     - **稳定性**：长播 / 断网恢复 / 切源 / 锁屏暂停再亮屏状态一致性（`MovPerf` rebuffer / error / pauseDrift）
     - **流畅与响应**：冷启动 TTID + 点播/切歌 TTFA + `dumpsys gfxinfo` 掉帧
     - **内存**：前后台 `dumpsys meminfo` PSS + `onTrimMemory` 触发情况
     - **功耗与唤醒**：`tools/power-test.ps1` + `NeriPower` 确认 Offload 命中率与 CPU/唤醒未退化

---

## 四、真机埋点与基线抓取操作

Android 端已内置零轮询、纯事件驱动、默认关闭的 `MovPerf` 诊断埋点（`MovPerfDiagnostics.kt`），**Release 包无需重编或 Root 即可通过 ADB 属性动态开关**：

```powershell
# 1. 开启真机 MovPerf 细粒度埋点（跨重启生效，平时默认关闭、零开销）
.\tools\android-perf-baseline.ps1 -Action enable

# 2. 日常使用或跑一轮重度场景（冷启、大歌单、切歌、三屏横滑、切后台回前台、锁屏暂停）后，一键采集全维度报告
.\tools\android-perf-baseline.ps1 -Action capture -Label baseline-v1 -ColdStartRuns 5

# 3. 测完关闭埋点，恢复默认零日志状态
.\tools\android-perf-baseline.ps1 -Action disable
```

熄屏长听功耗对比继续使用 `.\tools\power-test.ps1`。所有原始快照与汇总报告默认输出到 `perf-results/`（忽略不入库）或随优化 PR 附上摘要。
