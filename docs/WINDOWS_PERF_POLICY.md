# Mov. Windows 端性能优化优先级、冲突矩阵与实测门禁

> 适用范围：Mov. Windows 桌面端（Tauri v2 + Rust / CPAL-WASAPI / Symphonia + Vue 3 / Pinia / WebView2）性能、资源、稳定性与底层链路优化。  
> 任何新一轮 Windows 性能排查或改动，**一律以本文档与当前源码、本机实测数据为准**；旧审计文档仅作背景线索，不得作为决策依据。

---

## 一、优先级总排序（5 级：P0–P4，高优一票否决低优）

> 核心思路：围绕听众最根本的主路径 **「搜得到 → 点得响 → 播得稳 → 拖得动」** 排序；P0/P1 是主动优化主战场，P2 是外围流畅体感，P3/P4 是防回归护栏。

| 排名 | 优化维度 | 核心关注指标（必须可采集、可对照） | 决策原则 |
| :---: | :--- | :--- | :--- |
| **P0** | **核心链路可用性与稳定性**<br>（搜得到、点得响、播不断、不丢数据） | • **起播成功率**：首次直接成功 / 经重试、换 CDN 候选或记忆续播回退 00:00 才成功 / 最终失败（分音源）<br>• **搜索可用率**：各源成功率、超时率、B 站 `-412`/冷却触发率、聚合至少一源可用率<br>• **播放连续性与状态正确性**：长听 WASAPI underrun = 0、远程按需读重试与断流次数、Seek 成功率、分 P/切歌不错播、队列/统计/同步原子落盘不丢数据、安全边界不降级 | **不可违背的硬底线**。任何性能、内存或省电改动都不得推高失败率、回退率、爆音或断播率。 |
| **P1** | **核心听歌响应速度与尾延迟稳定**<br>（搜得快、点得响、拖得动、不抽风） | • **搜索速度**：**TTFR（首条可点播结果出现）** + 全量/扩展补齐耗时（拆：词典就绪 / 首词 RTT / 扩展词增量 / 渲染）<br>• **全链路起播 TTFA**：从**点击曲目那一刻**到**后端流就绪并开始出声**（按 `音源 × 路径[本地下载/磁盘缓存/预取/在线]` 拆段：`点下→分P查询` / `缓存查找` / `拿流直链(含重试与客户端回退)` / `CDN建连探头+起播缓冲→出声`）<br>• **Seek 拖动到恢复出声耗时**（重点看 ≥45 分钟长录音与 YouTube/fMP4）<br>• **稳定性分布**：全部延迟必须同时看 **P50 + P95 + P99 + 慢样本占比（>2s）**，不只看中位数 | **第一体感主战场**。权重明确高于冷启动、闲置 CPU 微调、内存账面数字与包体；不仅压中位数，更要砍掉“偶发卡 4–10 秒”的 P95 尾延迟。 |
| **P2** | **外围交互流畅度与冷启动** | • 冷启动到主窗口可见（TTV）及可交互（TTI）<br>• 大歌单/大队列打开、筛选与滚动帧率、弹窗打开耗时 | 消除主线程长任务（同步词典解析、大 JSON 序列化、重复图像解码、无虚拟化 DOM），同时不拖慢首次搜歌/点歌。 |
| **P3** | **资源与长听防回归护栏**<br>（闲置功耗 / 进程树内存 / 网络与磁盘缓存边界） | • 空闲/暂停/最小化 CPU%（目标 < 0.2%）、Rust/Tokio 唤醒与磁盘写放大（`WriteOps`）<br>• Rust + WebView2 专属进程树 Working Set 与 Private Commit（长会话无泄漏）<br>• 重复下载率、跨 IPC 载荷、封面/音频缓存有界淘汰且不阻塞 Tokio 异步线程 | **防回归红线，不倒退即可**。绝不为了压账面内存或减少预取去牺牲 P0/P1 的起播速度与抗抖动裕量。 |
| **P4** | **安装包/二进制与前端首包体积** | • `mov-desktop.exe`、`dist/assets/index-*.js`、`vendor-*.js`、死代码清理 | 最低优先级。在无损功能与 P0–P3 前提下顺手优化。 |

---

## 二、常见跨维度冲突矩阵（出方案前必须先核对）

| 冲突双方 | 代码中的典型位置 | 默认裁决 |
| :--- | :--- | :--- |
| **搜索首屏速度 ↔ 多语言扩展词召回完整度** | `stores/search.ts`、`views/ExploreView.vue` | **首词即出、扩展词后台增量合并**。原词返回立刻渲染，扩展词后台错峰拉取合入；用户已往下滚时保持视口不跳动（复用 `hasDeferredUnifiedUpdate` 机制）。非 B 站扩展词不得因单条慢请求拖死首屏。 |
| **点击响应 ↔ B 站分 P 元信息查询** | `views/ExploreView.vue`、`composables/useBiliPartsActivation.ts`、`modules/playback/biliParts.ts` | 悬停/按下提前预热分 P 信息；查到的单 P `cid` 与元信息直接透传给播放器，避免再走一次无 CID 在线解析；整段点击前等待纳入端到端 TTFA。 |
| **YouTube 起播速度 ↔ 客户端回退稳定性** | `src-tauri/src/api/youtube/playback.rs` | `ANDROID_VR` 依赖的 `visitorData` 允许低成本后台预热；单客户端请求设合理超时、明确不可恢复错误立即回退，避免串行死等把 P95 拉到十秒级。 |
| **播放抗抖动/无爆音 ↔ 首播速度、唤醒与内存** | `audio/player.rs`（6s `PcmRing`）、`audio/remote.rs`（`REMOTE_PROGRESSIVE_MIN_BYTES=32KB`、20–60s 稳态预取） | 保住 6s PCM 环形缓冲、MMCSS `Pro Audio` 与 20–60s 稳态预取；首包渐进起播与后台流接收兼顾低 TTFA 与零 underrun。 |
| **冷启动速度 ↔ 首页/首次搜索可用速度** | `HomeView.vue`、`classicalCatalog.ts`、`stores/search.ts` | 首屏不阻塞主线程解析 4 MB gzipped 完整词典；但进入搜索时必须监控词典等待耗时，避免冷启省下的时间变成首次搜索卡顿。 |
| **数据不丢失 ↔ 磁盘写放大与 UI 卡顿** | `stores/player.ts`、`stores/history.ts`、`stats/mod.rs`、`commands/library_cmd.rs` | 暂停/切歌/退出立即落盘；播放期高频（15s）仅写轻量进度，统计与歌单写盘走 `spawn_blocking` 并合并刷盘。 |

---

## 三、三档实测门禁

1. **A 档：零冲突的帕累托改进（单测 + 构建验收直接落）**
   - 例如：复用已查询分 P 信息、预热 `visitorData`、移除冗余全图解码、把同步磁盘 I/O 移入 `spawn_blocking`。
   - 验收：`cargo test --lib` + 前端单测 + `pnpm build`（含 `check-shell-css.mjs`）。
2. **B 档：局部权衡改动（先测“受益项 + 对立项”一对本机基线，再落改动复测）**
   - 例如：搜索首词渐进发布、非 B 站扩展词超时/增量策略、YouTube 回退超时调整、词典延迟时机、解码批次大小。
   - 验收：运行 `.\tools\windows-perf-baseline.ps1` 采集 Before/After（含 P0/P1 真实搜索与点播会话指标），并跑 `pnpm test:window-layout` 确认窗口布局与交互零回归。
3. **C 档：触碰核心音频/搜索/同步/安全链路的架构级改动**
   - 必须完整覆盖：
     - **P0 稳定性**：搜索成功率/风控率、起播首次成功率/重试率/候选回退率、Seek 成功率、WASAPI underrun / 按需读重试数
     - **P1 核心速度与尾延迟**：搜索 TTFR & 全量（P50/P95）、端到端起播 TTFA 分段（P50/P95/>2s 占比）、Seek 延迟
     - **P2/P3/P4 护栏**：冷启动 TTV、进程树内存（Rust + WebView2）、空闲与播放期 CPU/IO、包体与全套 Rust + JS + Playwright 测试

---

## 四、本机基线抓取操作

使用仓库内置的 [windows-perf-baseline.ps1](../tools/windows-perf-baseline.ps1)，既采集进程树系统指标（冷启 TTV / 内存 / CPU / IO / 包体），也汇总当前会话的 **P0/P1 搜歌、点播 TTFA、Seek 与稳定性诊断事件**（由应用内存诊断模块零轮询落盘至 `%APPDATA%\Mov\perf-events.jsonl`）：

```powershell
# 1. 自动启动 Release 版 mov-desktop.exe，测冷启动 TTV + 静置采样 15 秒 CPU/内存/IO + 包体统计
.\tools\windows-perf-baseline.ps1 -Action benchmark -Label before-win-opt -SampleSeconds 15

# 2. 对当前会话（跑完多音源搜索、点歌、切歌、Seek 后）采集实时系统快照 + P0/P1 搜播稳全维度报告
.\tools\windows-perf-baseline.ps1 -Action capture -Label search-play-before -SampleSeconds 15

# 3. 仅重算最近会话的 P0/P1 搜索/起播/Seek/稳定性报告（或清空旧事件再开新测试）
.\tools\windows-perf-baseline.ps1 -Action reset-events
.\tools\windows-perf-baseline.ps1 -Action report -Label search-play-after
```

所有原始数据（`meta.json`、`processes.txt`、`bundle-sizes.txt`、`perf-events.jsonl`、`summary.md`）输出到 `perf-results/<timestamp>-win-<label>/`。
