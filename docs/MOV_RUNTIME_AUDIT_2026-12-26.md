# Mov. 运行时与冗余代码审计

2026-12-26，基于 `8dd82882f` 加当前工作区的未提交改动。下文保留实施前的复现记录，行号和基准数据对应当时的代码。修复和测试均在本地完成，未部署生产服务。

## 2026-12-26 修复进度

| 范围 | 已修改 | 验证边界 |
| --- | --- | --- |
| Windows 分 P | 队列补齐、恢复、在线解析、离线清单、重下与取消统一识别 CID。删除整稿按分 P 保留同步标记，避免 WebView 丢失 64 位歌曲 ID 精度 | [队列与恢复](../desktop/scripts/test-bili-parts.mjs)、[模拟下载](../desktop/scripts/test-download-store.mjs)、[真实 Pinia 历史](../desktop/scripts/test-catalog-history.mjs) 和 Rust 单元测试。仍需两台设备验证一轮离线重启及两轮同步 |
| Windows 搜索与界面 | 长列表复用曲目检索文本，完整词典按需加载。统计和智能歌单将识别与排序分开。移除旧布局入口和未使用的动画，保留旧组件源码。合并短时间内的下载校验，暂停时过滤重复位置事件 | [曲库回归](../desktop/scripts/test-catalog-history.mjs) 用 1,000 首测试曲目连续更换六次查询，新增识别次数为零。另有[搜索翻页](../desktop/scripts/test-bili-search.mjs)测试。未测真实 WebView2 绘制与功耗 |
| Android | 接力上报从播放器读取进度，兼顾加载、拖动和失败重试。处理卡片在下次刷新前过期的情况，减少睡眠定时器的重复通知和跳过区间的重复读取 | JVM 测试覆盖进度估算、睡眠定时、跳过规则和队列。离开播放页后锁屏、弱网切换与通知刷新仍需真机验证 |
| 云端和跨端 | 修复 Windows 接力卡片过期后停止刷新。会话未到更新时间时跳过 UPDATE，保留数据库并发条件 | [桌面时钟模拟](../desktop/scripts/test-handoff-store.mjs)及[本地 SQLite 测试](../desktop/cloud-sync/test/playback.mjs)，未向线上发送数据 |

本轮保留 Android 分区缓存和音频解码线程的等待策略。第 13、16 项所需的实机数据仍不足。

## 桌面布局与单 P 交互回归

清理旧布局时一并移除了当前窗口依赖的网格和颜色变量，导致导航栏撑满窗口。现已恢复主布局、主题映射与窄窗口规则。启动进程和类型检查都无法验证元素的位置。

- 正式构建会执行 [CSS 检查](../desktop/scripts/check-shell-css.mjs)，验证生产产物中存在导航、顶栏、内容和底栏的网格规则。去掉主窗口选择器的反例会被拦截。
- 在 desktop 目录执行 `pnpm build` 后，可使用 `pnpm test:window-layout` 运行[窗口交互测试](../desktop/scripts/test-window-layout.py)。测试使用 Python Playwright 和已安装的 Edge，本地加载正式版网页资源，模拟 Tauri 返回值。覆盖窗口尺寸、折叠、歌单、播放页、队列、弹窗、搜索翻页、单击选中、双击、右键和直接播放。模拟播放指令与真实音频输出需分开验证。
- Android 首页「新更新」与「最近浏览」共用[分 P 判定](../app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/HomeBiliVideo.kt)。单 P 直接播放并记录浏览，多 P 打开选集。检查首次点击、缓存命中、合集中的单 P、空列表、无效 CID 和错稿返回的[单元测试](../app/src/test/java/moe/ouom/neriplayer/ui/screen/tab/HomeBiliVideoTest.kt)已通过。

## 五份审计合并后的处理顺序

1. **播放和数据正确性**。先用第 1–6 项建立跨模块回归，重点是错播、恢复错位、历史删除和接力时序。规范曲目身份后再复用识别结果。
2. **用户直接等待的操作**。性能优化首选第 14 项的长列表筛选，其次为第 7 项的历史同步。两者已有独立的本地对照，适合分别改动和验证。
3. **后台和包体**。第 8 项减少会话更新的空操作，第 10 项隔离旧版入口，第 12 项合并重复刷新。保留旧组件中的未提交功能修改，验证当前入口覆盖后再决定清理范围。
4. **需要设备验证的工作**。第 15、16 项先测首屏交互、真实搜索覆盖和音频线程调度。保留完整曲库，避免激进调整音频缓冲。

## 建议先处理的三个问题

| 用户操作 | 观察到的行为 | 证据 |
| --- | --- | --- |
| 已下载某投稿 P1，再播放 P2 | P2 查到 P1 的本地文件 | 本地内存清单与实际查找函数 |
| 从只含 P1 和 P3 的队列点 P3，补齐后重开 | 播放时为 P3，重开选中 P2 | 真实队列补全函数和持久化模块，模拟分 P 数据 |
| 另一设备持续播放，桌面首页保持前台 | 接力卡片可能停止刷新，点击时又跳到新位置 | 真实 Pinia store、可控时钟和模拟服务 |

建议先把这些复现条件写成回归测试，再按下载、队列、接力分别修复。当前的模块测试能在这三个问题存在时通过。

## 一、同一投稿的不同分 P 在哪里被混淆

### 1. 下载和离线播放

依据 [分 P 构建](../desktop/src/modules/playback/biliParts.ts#L179)、[下载状态](../desktop/src/stores/download.ts#L417)、[下载优先路径](../desktop/src/stores/player.ts#L1366) 和 [Rust 下载清单](../desktop/src-tauri/src/commands/download_cmd.rs#L761)。

用同一 BV 构造 CID 101、102。仅把 101 的文件加入内存下载清单。102 通过远程曲目判断，查找却返回 101 的文件。实际播放优先打开下载文件，文件存在且可读时不会进入带 CID 的在线解析。下载去重、进行中任务、重下和删除也要检查。

先在本地文件命中时校验分 P。随后给下载任务和清单统一使用能区分 CID 的键，保留平台原始 ID。旧清单缺 CID 时避免把一个文件匹配到所有分 P。验收覆盖两 P 分别下载、重启、离线播放、单独取消和删除。

### 2. 自动补全改变了当前项的索引

依据 [播放入口](../desktop/src/stores/player.ts#L1319)、[自动补齐](../desktop/src/stores/player.ts#L1135)、[保存与恢复](../desktop/src/modules/playback/playerState.ts#L109)。

同一 BV 已有 CID 列表 [101, 103]，选中 103，初始索引 1。自动补齐按共享 ID 先命中 101，在后面插入 102。新队列为 [101, 102, 103]，索引仍为 1。完整队列序列化后重新恢复，因同稿 ID 相同且无独立 playlistKey，槽位校验接受了 102。切歌令牌保护能过滤晚到的旧请求，本例发生在仍然有效的请求中。

按分 P 身份合并后重新定位当前项，同步考虑乱序播放的索引及手动排序。恢复时校验 CID，兼容不含该字段的旧存档。测试需把补齐、保存、恢复、下一首连在一起，还要保留用户队列中的其他曲目。

### 3. 在线解析和队列各自解析 CID

[队列](../desktop/src/modules/playback/playbackQueue.ts#L20)和[分 P 识别](../desktop/src/modules/playback/biliParts.ts#L123)支持 syncPayload.cid。[音源与缓存键](../desktop/src/modules/playback/playbackSource.ts#L438)只读 subAudioId、sub_audio_id 和顶层 album。仅含旧 cid 的同一 AID 两条记录，分别传入 471、472，模拟解析时共用缓存键 bili-123456-high，第一次请求的 cid 为 null。换用 subAudioId 后恢复独立请求。

提取不依赖 Tauri 的纯函数，统一字段优先级和正整数校验。回归覆盖仅 cid、两种 subAudioId 拼写、嵌套与顶层专辑字段以及无 CID 的整稿。分组显示和播放单条曲目仍需不同的身份粒度。

### 4. 删除整稿历史的同步范围

[最近播放](../desktop/src/views/RecentView.vue#L76)按稿件聚合有明确用途。[移除操作](../desktop/src/stores/history.ts#L225)清空同 ID 的三条分 P 后，实测本地剩 0 条，发送的删除标记只有 1 条。后端[按单首匹配删除标记](../desktop/src-tauri/src/sync/merge.rs#L1072)，另两条远端旧记录存在回流风险。此回流尚未在真实设备上验证。

此外，[前端](../desktop/src/stores/history.ts#L87)把扩展专辑字段中 CID 后面的 BV 和标题也纳入计算，[Rust](../desktop/src-tauri/src/sync/manager.rs#L904)只取 CID。应统一往返身份映射，并为实际移除的每条记录保留删除标记。验证两设备分别播放不同分 P、整稿移除、同步两轮、再主动重听一个分 P。

## 二、接力和 Android 低功耗

### 5. 正常上报也可能让桌面卡片提前停止刷新

[桌面接力 store](../desktop/src/stores/handoff.ts#L52)按本地读取时间等待 60 秒再刷新，[进度估算](../desktop/src/modules/playback/handoff.ts#L8)按上报时间满 90 秒过期。一旦过期，定时器就被清除。

复用 [store 测试](../desktop/scripts/test-handoff-store.mjs) 的模拟时钟、真实 Pinia 和模拟 Tauri。首次读取时远端上报已过去 35 秒，上报位置 10 秒，速度 1 倍。发送端保持每 60 秒上报，桌面保持焦点，期间无其他刷新事件。

| 本地经过时间 | 事件 |
| --- | --- |
| 25 秒 | 远端正常更新，位置 70 秒 |
| 55 秒 | 桌面旧样本满 90 秒，停止定时器 |
| 60 秒 | 原本计划的刷新没有发生 |
| 180 秒 | 期间自动读取 0 次，显示上次位置 10 秒。点击触发强制刷新，交给播放器的位置为 222 秒，含 3 秒回退 |

初始样本年龄 29 秒的对照组在三分钟内自动读取 3 次。Android [接力卡片](../app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/PlaybackHandoffCard.kt#L31)也会在过期时退出循环，两端在恰好第 60 秒的执行顺序不同。

建议将卡片显示的逐秒估算与远端数据刷新分开。可见且前台的卡片到期时做一次受节流约束的确认，失败或仍旧时回到上次确认的位置。避免对暂停或不可见页面无限重试。验收应包含初始年龄 29、30、35、59 秒，以及请求失败、远端暂停、换曲和设备接管。

### 6. Android 离开播放页后上报的数据可能停更

静态追踪发现，[低功耗进度循环](../app/src/main/java/moe/ouom/neriplayer/core/player/playback/PlayerManagerPlaybackExtensions.kt#L2269)在已开始正常推进、播放页不可见、无外部歌词、跳过规则、一起听或单曲循环等条件下会退出。[接力心跳](../app/src/main/java/moe/ouom/neriplayer/data/sync/webdav/MovPlayback.kt#L160)仍每分钟读取位置，playing 状态使用可能停更的 Flow，paused 状态才直接读已加载的播放器。

保留低功耗策略，尝试只在心跳触发时采样对应媒体的实时位置，保护加载和拖动中的状态。用冻结 Flow、推进播放器的测试以及熄屏真机连续三轮上报验证。另需测 [finish](../app/src/main/java/moe/ouom/neriplayer/data/sync/webdav/MovPlayback.kt#L171) 异步发出终态后立即重置会话时，网络失败是否应保留一次受账号、会话和序号约束的补报。

## 三、可以量化的重复工作

### 7. 历史同步重复计算相同身份

[同步入口](../desktop/src/stores/sync.ts#L377)等待 [applySyncPayload](../desktop/src/stores/history.ts#L266)。每条删除记录都从头遍历候选，逐个异步计算同一批曲目身份。

本机 Node 24.13.1 和真实 Pinia store，存储由内存替代。对照版本仅在单次 applySyncPayload 内按候选对象暂存 identity。没有持久缓存或生产代码改动。

| 固定输入 | 当前实现 | 临时缓存对照 |
| --- | --- | --- |
| 200 条 B 站候选 × 200 条均不匹配的删除记录 | 40,000 次身份计算 | 200 次 |
| 上述场景 5 轮中位数 | 1,518 ms | 9 ms |
| 100 条候选，100 条逆序匹配 | 5,050 次，匹配 100 条 | 100 次，匹配 100 条 |

这是刻意构造的未命中压力场景。临时缓存仍保留逐项比较，节省的是重复身份计算。若进一步按 songId 建索引，需保留空 album、空 mediaUri 时的匹配规则和候选顺序。应同时验证上一节的跨端 ID 差异，避免只加速错误匹配。

### 8. 每次心跳都执行一次会话更新时间检查

[Worker 验证会话](../desktop/cloud-sync/src/index.ts#L129)每次查询后都会执行一条带一小时条件的 UPDATE。条件已经限制实际写入次数。可以在第一次查询时一起读取 last_used_at，时间未到就省去第二条语句，并保留 SQL 条件防止并发覆盖。

复用 [Worker 测试](../desktop/cloud-sync/test/playback.mjs) 的内存 SQLite 和实际迁移。相同会话，初始 last_used_at 为 0，从第 0 分钟起每分钟发一个 PUT，序号递增。记录 SQL 调用和受影响行数。

| 累计 PUT | 原版 SQL 次数 | 内存对照 SQL 次数 | 两版累计实际更新的会话行数 |
| --- | --- | --- | --- |
| 60 | 180 | 121 | 1 |
| 61 | 183 | 123 | 1 |
| 62 | 186 | 126 | 2 |

原版与对照版均通过两项现有 Worker 测试。第 60 分钟整仍遵守原有严格小于判断。省下的是数据库调用，HTTP 请求数和实际会话更新次数未变。未测线上 D1 延迟和费用。

### 9. 下载完成和暂停后的重复工作

- [每首下载完成](../desktop/src/stores/download.ts#L201)后都调用[全量文件校验](../desktop/src-tauri/src/commands/download_cmd.rs#L646)，持有清单锁时还会扫描目录。已有 1,000 首后顺序新增 100 首且文件均在，理论累计检查 105,050 条。考虑按完成事件增量更新，批次结束再合并校验。保留外部删除、文件截断和崩溃遗留标记检查。
- [Rust 进度事件](../desktop/src-tauri/src/main.rs#L301)在暂停且位置大于零时仍会重复发送。最小化后一秒一次的门限对应每小时约 3,600 次事件。先去重相同播放代次、状态、位置和时长，保留暂停拖动、媒体键和恢复播放事件。实际 CPU 和电量收益待测。

## 四、清理边界与验证

在 desktop 目录额外启用 vue-tsc 的 noUnusedLocals 和 noUnusedParameters，src 内报告 20 个 TS6133 诊断。项目常规配置关闭这两项。[App.vue](../desktop/src/App.vue#L129) 的 runFlipTransition 没有调用者，且它是唯一让旧封面浮层进入动画状态的入口。可以连同专属样式一起核对。保留仍被调用的 nowPlayingMotionState 和关闭时使用的封面快照。20 条诊断不等于 20 个能直接删除的功能。

本地 Node 回归命令，在 desktop 目录运行。

```powershell
node --test scripts/test-bili-parts.mjs scripts/test-player-state.mjs scripts/test-download-cancellation.mjs scripts/test-playback-handoff.mjs scripts/test-handoff-store.mjs cloud-sync/test/playback.mjs scripts/test-classical-search.mjs scripts/test-classical-parity.mjs
```

本轮以上 9 项通过。Android 使用工作区已有编译产物运行五组 JUnit、32 项通过，未重建，不能证明当前源码已通过。未对真实 Tauri 窗口、真机功耗、真实云同步或实际音频输出做端到端验证。

## 五、Antigravity 二复核补充

Gemini Neon Extra High 独立定位到第 2、3 项同一条队列与音源解析路径。以下为新增证据及对初步建议的修正。

### 10. 旧版播放器仍进入当前发行构建

[Vite 配置](../desktop/vite.config.ts#L10)将开关固定为 true。[主界面](../desktop/src/App.vue#L548)实际挂载 MovFooter 和 MovListenView，旧 MiniPlayer、NowPlaying、SideNav、TitleBar 仅由另一分支引用。新功能若只写入旧组件，用户在当前构建中看不到。

使用 Vite 6.4.2 的 build API 做两次生产构建，均设置 write 为 false。对照组仅在内存中通过 pre transform 去掉 App.vue 的旧布局 v-else 和这四个静态导入，其他源码保留。统计全部输出的 JS 和 CSS 文件，包含延迟加载的文件。

| 统计口径 | 当前构建 | 移除旧入口的对照构建 | 差额 |
| --- | ---: | ---: | ---: |
| JS 字节 | 1,378,345 | 1,168,969 | 209,376 |
| CSS 字节 | 394,807 | 304,571 | 90,236 |
| JS 和 CSS 合计字节 | 1,773,152 | 1,473,540 | 299,612（16.9%） |
| 逐文件 gzip 后合计字节 | 543,027 | 465,803 | 77,224（14.2%） |

对照组不再生成 lyrics-core、HyperBackground、LyricsView 的独立 JS 和 CSS 文件。该实验衡量前端产物大小，未测首屏、安装包、常驻内存或功能等价性。旧组件有未提交修改，且两份歌词测试直接读取 NowPlaying.vue。应先核对当前 Mov. 界面是否具备所需交互，保留改动，验证入口隔离，再决定是否清理源文件。暂不采纳一次删除约 1.1 万行代码的建议。

### 11. 整稿标识和原标题的两组对照

- 对无其他 BV 来源、id 为 -123、source 为 bilibili、album 为 `Bilibili||BV1Q4y1x7x9z` 的记录，[来源身份函数](../desktop/src/modules/sourceInspector/identity.ts#L59)返回 null，[分 P 模块](../desktop/src/modules/playback/biliParts.ts#L102)能取出 BV。若 id 或其他字段已包含 BV，问题可能被掩盖。
- 使用相同的带 BV 曲目 ID，空 CID 的缓存键末尾为 `-high`，占位 CID 0 却产生 `-0-high`。两者都代表未指定分 P。建议正整数校验和整稿回退复用同一实现，并保留独立 CID 的缓存隔离。
- 把 `A &amp; B` 传给[原标题弹窗](../desktop/src/components/mov/MovOriginalTitleModal.vue#L57)使用的两条处理路径，分别得到 `A &amp; B` 和 `A & B`。比较前应统一解码，避免把编码差异展示成不同标题。

### 12. 可以局部精简的工作

- [添加到歌单](../desktop/src/components/AddToPlaylistDialog.vue#L157)成功后手动刷新侧栏，而 [Rust 同时发出事件](../desktop/src-tauri/src/commands/library_cmd.rs#L251)，[侧栏监听器](../desktop/src/stores/movWorkspace.ts#L250)又请求一次。先合并同一操作的刷新，通过 playlist-io 日志计数。保留云同步和其他窗口变更通知。实际读盘次数受页面挂载和调度影响。
- [前台标题接口](../desktop/src/stores/classicalCatalog.ts#L193)固定给出 ORIGINAL，[底栏](../desktop/src/components/mov/MovFooter.vue#L50)遇此值直接放弃截取，但仍注册 ResizeObserver 和隐藏测量元素。若保持原标题策略，可移除这段测量，验证窄窗口省略号和副标题。保留智能歌单、搜索与统计使用的后台识别。
- desktop/src/utils 中 12 个只转发导出的兼容文件，在前端、脚本、云同步和网站未检出直接路径引用。删除前仍应跑完整类型检查和构建。
- [中文启动器测试](../app/src/androidTest/java/moe/ouom/neriplayer/util/platform/LauncherLocaleResourceTest.kt#L25)仍要求旧品牌名，当前[中文资源](../app/src/main/res/values-zh/strings_common.xml#L4)为 Mov.。保留三项中文快捷方式断言来检查语言回退。未运行设备测试。[一起听协议脚本](../desktop/scripts/test-listen-together-protocol.mjs#L8)自写了受测函数，需要改为导入生产实现或合并有效断言。

### 13. 暂不合并 Android 的视频缓存

[分区查询](../app/src/main/java/moe/ouom/neriplayer/core/api/bili/BiliClient.kt#L1091)内部没有向通用缓存回填的确成立，但其[实际调用方](../app/src/main/java/moe/ouom/neriplayer/ui/viewmodel/tab/MusicUpdatesViewModel.kt#L681)在请求前后读写 partitionCache。现有证据无法判断多次请求的频率。先统计跨页面及并发未命中情况，避免把缺少合集信息的普通视频响应当作完整合集。

## 六、Antigravity 一的桌面性能审计与独立复测

### 14. 513 条不同曲目就可能让下一次筛选全部重新识别

[本地歌单](../desktop/src/views/LocalPlaylistView.vue#L187)在分批渲染之前先过滤全表。[识别与显示缓存](../desktop/src/stores/classicalCatalog.ts#L149)各容纳 512 项，按插入顺序淘汰。对 513 个不同的键按相同顺序扫描，第二轮读第一项时会挤掉即将需要的第二项，之后依次未命中。重复曲目、不同遍历顺序或不同页面的实际命中率可能不同。

独立复测使用 Node 24.13.1、真实 Pinia store、完整曲库，替换设置和本地资源读取入口。以 10 种中英文标题及不同 ID、卷号生成列表，包裹实际 engine.recognize 统计调用。输入「舒」再改为「舒曼」，512 首第二次调用 0 次，513 首第二次调用 513 次，1,000 首第二次调用 1,000 次。

[匹配函数](../desktop/src/modules/classical/classicalSearch.ts#L1275)还会逐曲重复处理查询词。内存对照组针对固定列表预先准备曲目的中英文检索文本，每次输入仅解析一次完整查询、概念和同义词。七个查询分别为「舒」「舒曼」「舒曼 o」「舒曼 op13」「beeth」「mahler 9」「zzzzzz」。

| 1,000 首曲目的单轮 Node 对照 | 当前实现 | 内存原型 |
| --- | ---: | ---: |
| 单独准备整表检索文本 | 无，成本计入逐次筛选 | 305 ms |
| 「舒曼 op13」单次匹配 | 707.84 ms | 6.02 ms，已预热 |
| 七次筛选累计，含准备时间 | 4,199.38 ms | 约 323.47 ms |
| 逐曲逐次匹配差异 | 基准 | 7,000 次比较中 0 次差异 |

结果限于固定输入和算法耗时，未包含 Vue 更新、DOM 绘制或真实输入事件。首次预处理仍有成本，可按活跃页面分批准备。优先提取单次查询计划，再复用当前列表的检索文本。曲名、作者、额外展示文本、分 P 信息、词典或识别证据变化时应失效。切换列表和账号时释放无用数据。仅扩大缓存会把失效分界推到更大的列表。

另一个相同模式出现在[智能歌单排序](../desktop/src/views/SmartListsView.vue#L82)和[统计维度](../desktop/src/views/PlaybackStatsView.vue#L58)。识别结果可与展示排序分开计算，验证纯排序时新增识别次数为零。

### 15. 启动时的曲库开销与不可丢失的搜索能力

[创建 store](../desktop/src/stores/classicalCatalog.ts#L120)时先读基础词典，再启动完整词典加载。首页和底栏显示原标题无需等待完整词典。Antigravity 一在五个独立 Node 进程测得完整词典 JSON 解析与构建合计中位数约 350 ms。这是同步计算耗时，未测真实 WebView2 冻结时长。解压等待时间应另计。

独立比较两版 [搜索索引](../desktop/src/modules/classical/classicalSearch.ts#L922)，两者都有 969 个概念，但引用不同词典。对 8 个查询比较各平台搜索计划，6 个一致，另 2 个有实质差异。

- BWV 582 在完整词典下多出 Bach Passacaglia and Fugue in C minor。
- 梅特纳在基础词典下只提交中文，完整词典额外加入 Nikolai Medtner，且 YouTube 优先使用英文。

可试验把重计算移出首屏交互阶段。若复用公共概念表，必须切换底层词典引用。完整词典到达后应能更新仍有效的搜索，防止旧请求覆盖用户已经修改的查询。回归覆盖上述两例以及中文、作品号和多语言别名。现有古典一致性、搜索扩展、智能歌单三个脚本本轮均通过。

### 16. 播放进度刷新与解码等待需要分开测

[前端进度插值](../desktop/src/stores/player.ts#L1015)在播放时逐帧更新。[底栏](../desktop/src/components/mov/MovFooter.vue#L117)和[播放页](../desktop/src/components/mov/MovListenView.vue#L48)直接消费毫秒值。暂停且无待确认拖动时前端会停表。可隔离进度组件，按秒更新文本，拖动保留即时反馈。需测实际组件更新、帧耗时和拖动延迟。

[Rust 解码线程](../desktop/src-tauri/src/audio/player.rs#L2416)只在环形缓冲区写不下一帧时进入这一等待分支。播放中休眠 2 ms，暂停时通常使用最长 20 ms 的条件变量等待。调度间隔无法直接换算为实际唤醒次数或功耗。先采集播放和暂停时的线程数据，再测试恢复、切歌、变速、输出设备切换以及缓冲欠载。第 9 项的 Rust 进度事件是另一条路径，需分别计数。
