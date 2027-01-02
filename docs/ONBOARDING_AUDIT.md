# 新手引导核对表

首次启动只处理平台连接、Mov. 账号和开放统计。页面提示只解释看不见的手势、会误解的结果，或藏得深的入口。用户能从按钮读到的操作不用再弹一次。

## 实测范围

Android 使用独立的 `.classical.demo` 包，Windows 使用桌面前端 Stub。录制时打开 `mov_demo_hints` 或 `demoHints=1`，宣传素材默认关闭。设置里的「新手引导」会重置一次性提示。没有在正式账号上做提交或撤销测试。

| 场景 | 提示内容与触发条件 | 验收证据 |
| --- | --- | --- |
| 两步欢迎页 | 跳过后还能听什么，平台登录与同步的区别，开放统计上传范围 | [手机](../.tmp/demo_videos_preview/00_android_onboarding_audit.mp4) · [桌面](../.tmp/demo_videos_preview/00_desktop_onboarding_hints_audit.mp4) |
| 探索 | 中文名能找到外文版本，手机还可以贴链接 | [手机](../.tmp/demo_shots_preview/audit_03_explore_hint.png) · [桌面](../.tmp/demo_shots_preview/audit_desktop_03_explore_hint.png) |
| 媒体库 | 不同平台与本地文件可以混排。桌面支持拖入左侧歌单 | [手机](../.tmp/demo_shots_preview/audit_04_library_hint.png) · [桌面](../.tmp/demo_shots_preview/audit_desktop_04_library_hint.png) |
| 首页为你推荐（桌面） | 说明「为你推荐」来自 B 站首页推荐并自动筛选音乐内容（`radar_coach`） | 待补录 |
| 智能歌单 | 演奏者分错了可以用 AI 整理。手机在首页智能歌单点「全部」后出现，详情页不再重复介绍分类和保存按钮 | [手机](../.tmp/demo_shots_preview/audit_05_smart_full.png) · [桌面](../.tmp/demo_shots_preview/audit_desktop_05_smart_hint.png) |
| 普通歌单 / 列表 | 手机当前列表至少两首时，长按进入多选；桌面在双击播放模式下提示可切为单击（`track_dblclick_v1`） | [手机](../.tmp/demo_shots_preview/audit_09_playlist.png) |
| 播放统计 | 有统计记录时说明实听时长与合演计算规则 | [手机](../.tmp/demo_shots_preview/audit_08_stats.png) · [桌面](../.tmp/demo_shots_preview/review_pc_hint.png) |
| 播放页 | 手机左右滑、右上角 `⋮` 气泡（音效、下载与自定义按钮）、长按红心选歌单（仅在红心位于标题右侧时显示气泡）、多 P 长按封面（若首开不是多 P，之后首次遇多 P 单独补弹封面底部胶囊）；桌面已移除 Q 键，快捷键以 `globalShortcuts.ts` 为准 | [手机](../.tmp/demo_shots_preview/audit_06_player_gesture_guide.png) |
| 多 P 选集 | 手机提示长按乐章进入多选。桌面移除了重复「多选」按钮和点击播放的说明 | [手机](../.tmp/demo_shots_preview/audit_07_multip_multiselect_hint.png) |

## AI 整理

两端都能从智能歌单、播放统计和原有备份设置打开。主操作为复制清单、粘贴 AI 回复。长清单直接导出。导入后即显示改动，词库外的名字需主动勾选，冲突不能保存。手动确认后才更新本机分类，能撤销最近一批。

- [Android 文件导入实录](../.tmp/demo_videos_preview/11_android_ai_review.mp4)使用 674 条历史分类快照，39 条建议默认跳过 5 条，手动取消 1 条，保存 33 条后撤销。系统文件选择器未入镜。
- [Windows 剪贴板实录](../.tmp/demo_videos_preview/11_desktop_ai_review.mp4)使用同一批标题重新识别，35 条建议中有 4 条词库外署名、1 条冲突，手动取消 1 条后保存 29 条并撤销。剪贴板由 Stub 模拟。

两段实录用本地示例回复，验证导入、差异、选择、保存和撤销。没有调用外部 AI，建议数量不代表识别准确率。Android 的演示清单独立于首页和统计图的示例计数，Windows 注入的是临时会话播放历史。演示包不内置个人听歌清单。

### 换一批演示曲目

从「AI 整理」导出清单后，在仓库根目录运行以下命令。脚本只读取本地文件，输出到 Git 忽略的 `.tmp`。曲名仍会反映听歌偏好，推送前需检查曲名和署名里是否夹有私人信息。

```powershell
python tools/android-test/review_seed.py "本机导出的清单.txt"
adb push .tmp/review-seed.json /sdcard/Android/data/moe.ouom.neriplayer.classical.demo/files/review-seed.json
```

重新打开隔离包中的「AI 整理」即可。使用隔离包重新导出的清单生成回复，原账号的批次号不能复用。删除隔离包目录中的 `review-seed.json` 后，整理页恢复使用内置的少量演示数据。

[新手引导与页内提示总览（HTML 图集）](../.tmp/onboarding_atlas/index.html)（由 `python tools/build_onboarding_atlas.py [--capture-desktop]` 生成） · [本地素材总览](../.tmp/demo_videos_preview/all_demos.html)
