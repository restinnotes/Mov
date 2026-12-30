# Mov. 首轮优化建议

2026-12-29 · 基于 `b174aa2ca` 和当时工作区的未提交改动 · [评审提示词](MOV_OPTIMIZATION_BRIEF.md)

这轮只提建议。先保护用户选择和播放正确性，同时为首次点击建立基线。使用本地模拟和源码走查，没有访问真实账号、连接生产服务、测量真机首音或改动应用。

## 首批只做三件事

### 1　先修双端平台登录同步的授权边界

用户可能先登录 B 站，再注册 Mov. 并选择加密歌单。[Android 引导](../app/src/main/java/moe/ouom/neriplayer/ui/onboarding/MovWelcomeOnboarding.kt#L752)、[Windows 引导](../desktop/src/components/mov/MovOnboardingModal.vue#L289)都写着平台登录需另行绑定，[说明](MOV_DISCLOSURE.md#L11)也承诺默认关闭。即使只发生在注册时，这个选择也值得优先保护。

**证据**　将 Windows 当前[注册方法](../desktop/src/stores/sync.ts#L396)与[绑定模块](../desktop/src/stores/accountBinding.ts#L285)放入内存，用假状态替代 Tauri 命令。六组断言通过，所有组初始平台同步均关闭。

| 模拟条件 | 除登录和查询状态外，前端还请求了什么 |
| --- | --- |
| 注册，有总恢复码、本机已有平台登录、无云端凭据库 | 解锁、立即同步、恢复 |
| 同上，去掉总恢复码 | 无 |
| 同上，去掉本机平台登录 | 无 |
| 同上，把注册改为登录 | 无 |
| 登录，有总恢复码和已有云端凭据库，音乐库已解锁 | 恢复 |
| 同上，音乐库仍锁定 | 无 |

[Windows 后端](../desktop/src-tauri/src/sync/account_binding.rs#L739)会对能导出且该平台开关允许的凭据尝试加密上传。[Android 注册入口](../app/src/main/java/moe/ouom/neriplayer/ui/viewmodel/WebDavSyncViewModel.kt#L132)也可能[启用同步并调用上传](../app/src/main/java/moe/ouom/neriplayer/data/sync/webdav/MovAccountBinding.kt#L343)。模拟只证明前端发出命令，未证明真实上传成功。Android 仅核对源码。

**建议与验收**　把首次开启平台同步留给现有绑定入口。注册、输入歌单恢复码、查看状态都不应替用户打开已关闭的选项。覆盖首次未授权、明确关闭、已授权换机三种状态。前两种没有平台凭据写入，后者保留原有恢复能力。本机平台登录和歌单同步不受影响。不要删除既有云端数据。

### 2　先修 Windows 搜索点播后改主意仍被抢播

双击未缓存的 B 站单 P 录音 A，查询期间在底栏点下一首 B。[搜索页](../desktop/src/views/ExploreView.vue#L469)等待分 P，再调用播放器。[取消逻辑](../desktop/src/composables/useBiliPartsActivation.ts#L5)只跟踪当前组件，[底栏](../desktop/src/components/mov/MovFooter.vue#L138)不经过它。[播放器的请求编号](../desktop/src/stores/player.ts#L1202)在真正进入播放方法时才更新。

**证据**　内存中执行现有点击、分 P 查询控制与切歌逻辑，模拟网络和播放出口，得到 B → A。对照组在同页改点另一首，只收到 B。测的是指令顺序，未录制音频。

**建议与验收**　从用户发出点播意图时开始记录顺序。后续手动选曲生效后，旧请求可填缓存，但不能再播放、弹选集或写队列。验证单 P、多 P、键盘切歌和连续点击。不要把自然连播或收藏误当成用户改选。

顺手核对同一入口的单 P 编号。当前已查到 CID，[转成曲目时却未带入](../desktop/src/views/ExploreView.vue#L243)。模拟首次播放回填 CID 后再次点播，队列从一项增至两项。[远程解析](../desktop/src-tauri/src/commands/settings_cmd.rs#L181)还可能重复等待元数据。可复用[已有的单 P 处理](../desktop/src/components/mov/MovRecordingActions.vue#L53)，保留原题。验收同一单 P 重播不新增条目、同稿不同乐章不合并、旧队列仍可恢复。不要仅凭 BV 号去重。

### 3　先测首次点击到能用的时间

同一设备、同一批内容，分别记录进程重启后的第一次进入和当次进程内返回再进入。把首次安装引导单独记录，勿把清空用户数据当成冷启动。每条路径先做 5 对对照，保留逐次记录、中位数和最慢一次。若差异接近波动，补样再决定。

| 用户操作 | 可操作的终点 | 如何定位等待 |
| --- | --- | --- |
| 首页点搜索，再搜同一作品 | 输入框能接收文字，提交后第一条正确结果能点播 | 分开记录页面切换、输入防抖、词典就绪、首个音源返回和首条结果出现 |
| 首页打开本地歌单 | 第一行能点且播放的是目标曲目 | 分开记录页面挂载、读取歌单、首屏绘制和完整列表就绪 |
| 打开播放器再切歌 | 控件可用，切歌后听到目标录音 | 分开记录按下反馈、曲目确认、解析和首个音频帧，不把封面变化当出声 |

**Windows 搜索**　[首页已启动完整词典加载](../desktop/src/views/HomeView.vue#L291)，不能假定每次首次搜索都在等词典。[搜索模块](../desktop/src/stores/search.ts#L332)等待词典和全部音源，[页面](../desktop/src/views/ExploreView.vue#L729)也会在搜索中隐藏结果。模拟网易云先返回、B 站挂起，单源已可用，聚合仍为空。若真机主要等慢源，先显示已就绪的组，保留源内排序、别名召回和旧查询保护。慢源返回不能把指针下的目标挤走。若首批和全部结果接近同时出现，暂缓改造。

**Windows 本地歌单**　[页面](../desktop/src/views/LocalPlaylistView.vue#L300)先取所有歌单摘要，再取当前曲目。[摘要](../desktop/src-tauri/src/commands/library_cmd.rs#L70)与[曲目](../desktop/src-tauri/src/commands/library_cmd.rs#L210)分别[读取并解析同一份歌单文件](../desktop/src-tauri/src/library/playlist.rs#L60)。先对照现有日志与画面时间。若重复解析占主要等待，再考虑一次读取返回目标名称、封面和曲目，保留严格读取、分 P 去重和静默刷新。若主要时间花在绘制，放弃合并读盘。

**Android 对照**　聚合搜索已[分音源发布结果](../app/src/main/java/moe/ouom/neriplayer/ui/viewmodel/tab/ExploreViewModel.kt#L912)，[界面也按音源展示](../app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/ClassicalAggregateSearchResults.kt#L85)。测共同的检索词准备耗时即可，不要重复改造。打开本地歌单时，分别记录[等待曲库初始化](../app/src/main/java/moe/ouom/neriplayer/ui/viewmodel/playlist/LocalPlaylistDetailViewModel.kt#L223)、[列表准备](../app/src/main/java/moe/ouom/neriplayer/ui/screen/playlist/LocalPlaylistDetailScreen.kt#L1164)和首次能点播的时刻。对照小歌单与大歌单，只有差异随规模稳定增长时，才优先查全表处理。

## 其余候选为什么暂缓

| 候选 | 判断与下一步 |
| --- | --- |
| [Windows UP 主投稿](../desktop/src/views/BiliUploaderView.vue#L92) | 可以排在下一批首位。模拟切排序后旧请求覆盖新列表，另有搜索 A 后输入 B 未提交便翻页，混入 B 的第二页。影响范围比全局切歌窄。保留已提交条件，旧请求不得回写列表、错误或加载状态，验收「全部播放」与当前筛选完全一致。 |
| [Android 锁屏暂停后章节](../app/src/main/java/moe/ouom/neriplayer/core/player/playback/PlayerManagerPlaybackExtensions.kt#L1686) | 只有静态风险。低功耗停止采样后，普通暂停会保存位置，界面读数需另验。在 02:00 锁屏，跨章节到 12:00 从通知暂停，重开不播放，和前台暂停对照。若显示落后，只在同一曲目暂停时刷新一次，保留息屏停采样。 |
| [Windows 长队列保存](../desktop/src/stores/player.ts#L684) | Node 24.13.1 模拟 Vue 队列，预热 3 次后取 30 次，5,000 项的构造与序列化中位约 29 毫秒，未含写入。先确认 WebView2 滚动掉帧是否与约 15 秒一次的保存重合。无相关性就暂缓，别以降低保存频率换速度。 |

排序依据是后果、影响范围和证据强度。没有足够依据调整解码缓冲、全面预加载、恢复后台轮询或重写架构。
