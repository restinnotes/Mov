# Mov. Windows 端性能优化优先级、冲突矩阵与实测门禁

> 适用范围：Mov. Windows 桌面端（Tauri v2 + Rust / CPAL-WASAPI / Symphonia + Vue 3 / Pinia / WebView2）性能、资源、稳定性与底层链路优化。  
> 任何新一轮 Windows 性能排查或改动，**一律以本文档与当前源码、本机实测数据为准**；旧审计文档仅作背景线索，不得作为决策依据。

---

## 一、优先级总排序（6 级，冲突时高优一票否决低优）

| 排名 | 优化维度 | 核心关注指标 | 决策原则 |
| :---: | :--- | :--- | :--- |
| **1** | **播放稳定性、数据与状态正确性** | 长听无爆音/断播（WASAPI underrun = 0）、多源/分 P 不错播、同步/队列/统计不丢数据、安全边界不降级 | **不可违背的硬底线**。任何性能改动不得以牺牲音频缓冲安全裕量、断网可恢复性、分 P 身份一致性或磁盘原子写入完整性为代价。 |
| **2** | **交互流畅度、冷启动与切歌响应** | 冷启动到窗口可见（TTV）及可交互（TTI）、点歌/切歌 TTFA、拖动 Seek 延迟、大歌单/大队列滚动帧率与弹窗打开耗时 | **日常第一体感**。优先消除主线程长任务（同步词典解析、大 JSON 序列化、重复图像解码、无虚拟化 DOM 挂载）。 |
| **3** | **闲置/暂停/最小化功耗与低唤醒（笔记本续航）** | 空闲/暂停/最小化 CPU%、Rust 线程与 Tokio 定时唤醒频率、播放期持续 CPU% 与磁盘写放大（`WriteOps` / `sync_all` 频率） | 桌面端用户常整日挂机或后台听交响乐。暂停/空闲态应接近零唤醒（目标 CPU < 0.2%），播放期避免无意义高频轮询与每 15 秒全量落盘。 |
| **4** | **内存占用与进程树边界** | Rust 主进程 + WebView2 子进程树（Browser / Renderer / GPU）合计 Private Working Set 与 Commit、JS 堆大对象与缓存上限 | 守住长会话不泄漏、不把几十 MB Base64 封面或完整未虚拟化 DOM 长期钉在渲染进程堆内；但不为压账面内存破坏高频切换缓存。 |
| **5** | **网络请求效率、IPC 带宽与磁盘缓存边界** | 重复下载率、跨 IPC 序列化载荷体积（避免大图片 Base64 往返）、封面/音频磁盘缓存有界淘汰、Tokio 异步工作线程不阻塞 | 磁盘缓存是拿空间换切歌速度，要求有界且不阻塞异步运行时；封面与取色链路优先复用本地缓存与轻量提取。 |
| **6** | **安装包/二进制体积与前端首包大小** | `mov-desktop.exe` 体积、前端入口 `index-*.js` / `vendor-*.js` 体积、死代码与无用语言包拆分 | 最低优先级。但在无损功能前提下，动态加载非当前语言包、开启 Cargo Release LTO/strip 能同时改善冷启动页入速度与 DSP 吞吐。 |

---

## 二、常见跨维度冲突矩阵（出方案前必须先核对）

| 冲突双方 | 代码中的典型位置 | 默认裁决 |
| :--- | :--- | :--- |
| **冷启动速度 ↔ 首页智能歌单立即展示** | `HomeView.vue`、`classicalCatalog.ts`、`smartPlaylists.ts` | 首屏不阻塞主线程解析 4 MB gzipped 完整词典；优先展示已缓存的首页主题或回退卡片，在空闲/进入搜索·统计·智能歌单时再加载完整词典。 |
| **播放抗抖动/无爆音 ↔ 唤醒次数与内存** | `audio/player.rs`（6s `PcmRing`、`DECODE_BATCH_FRAMES`）、`audio/remote.rs`（`REMOTE_PREBUFFER=320ms`） | 保留 6s PCM 环形缓冲与 MMCSS `Pro Audio` 线程优先级；仅把暂停态 25ms 忙等改为条件变量挂起、把播放态微批次（256 帧）调大至安全大块（2048 帧）以大幅降低唤醒。 |
| **动态取色视觉体验 ↔ 切歌 CPU/内存/流量** | `colorExtractor.ts`、`image_cmd.rs`、`bilibiliCoverCache.ts` | 保留动态取色默认开启与平滑渐变；持久化封面 RGB 种子 LRU（重启命中零 IPC/零解码），去掉缓存读写中的冗余全图 RGBA 解码与双 `sync_all()`。 |
| **数据不丢失 ↔ 磁盘写放大与 UI 卡顿** | `stores/player.ts`、`stores/history.ts`、`stats/mod.rs`、`commands/library_cmd.rs` | 暂停/切歌/退出时保持立即落盘；播放期高频（15s）仅写轻量进度，不整份序列化播放队列与历史删除墓碑，统计与歌单写盘全部进 `spawn_blocking` 并合并刷盘。 |
| **视觉质感 ↔ GPU 合成与滚动帧率** | `MovListenView.vue`（`.listen-bg`）、`QueuePanel.vue`、`detail-view.scss` | 不改变布局结构和配色；大队列做窗口化/按需渲染，避免重复调用每行展示解析函数。 |
| **编译速度 ↔ 运行速度与 `.exe` 体积** | `src-tauri/Cargo.toml`（`[profile.release]`） | `dev` 保持增量快编（仅对 `symphonia*` 开 `opt-level = 2`）；`release` 开启 `lto = "thin"`、`codegen-units = 1`、`strip = "symbols"` 兼顾构建时长、DSP 性能与体积。 |

---

## 三、三档实测门禁

1. **A 档：零冲突的帕累托改进（单测 + 构建验收直接落）**
   - 例如：移除冗余全图 RGBA 解码、拆分 15s 进度持久化与整份队列序列化、把同步磁盘 I/O 移入 `spawn_blocking`、用 `tokio::sync::watch` 替换 10ms 轮询、动态加载非当前语言包、模板内去重调用。
   - 验收：`cargo test --lib` + 前端单测 + `pnpm build`（含 `check-shell-css.mjs`）。
2. **B 档：局部权衡改动（先测“受益项 + 对立项”一对本机基线，再落改动复测）**
   - 例如：首页词典延迟加载时机、解码批次大小与休眠水位、统计周期刷盘间隔、队列渲染窗口化。
   - 验收：运行 `.\tools\windows-perf-baseline.ps1` 采集 Before/After 数据，并跑 `pnpm test:window-layout` 确认窗口布局与交互零回归。
3. **C 档：触碰核心音频/同步/安全链路的架构级改动**
   - 必须完整覆盖：音频播放/暂停/切歌/Seek 稳定性、冷启动 TTV、进程树内存（Rust + WebView2）、空闲与播放期 CPU/IO 采样、全套 Rust + JS + Playwright 窗口测试。

---

## 四、本机基线抓取操作

使用仓库内置的 `tools/windows-perf-baseline.ps1`，严格按父子 PID 树隔离 `mov-desktop.exe` 及其专属 `msedgewebview2.exe` 子进程（不混入系统其他 WebView2 应用）：

```powershell
# 1. 自动启动 Release 版 mov-desktop.exe，测冷启动可见耗时 + 静置采样 15 秒 CPU/内存/磁盘 IO + 包体统计，然后自动关闭
.\tools\windows-perf-baseline.ps1 -Action benchmark -Label before-win-opt -SampleSeconds 15

# 2. 对当前已手动打开（例如正在播放或打开大歌单）的 mov-desktop.exe 采集实时快照
.\tools\windows-perf-baseline.ps1 -Action capture -Label playing-session -SampleSeconds 15
```

所有原始数据（`meta.json`、`processes.txt`、`bundle-sizes.txt`、`summary.md`）输出到 `perf-results/<timestamp>-win-<label>/`。
