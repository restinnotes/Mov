# 参与 Mov. 开发

[English](CONTRIBUTING_EN.md) · [项目首页](README.md)

本仓库维护的是面向古典乐迷的 Mov.，目标分支为 `classical-clean`。请以[该分支的实现](https://github.com/restinnotes/Mov/tree/classical-clean)和对应发布标签为准，不要把上游 NeriPlayer 的功能或安装包标成 Mov. 的版本。

## 准备变更

1. 按[构建与发布](docs/maintainers/build-and-release.md)准备 JDK、SDK 和子模块，并选对分支。
2. 涉及搜索或播放时，说明是 B 站、网易云、YouTube 还是本机文件；B 站还要区分合集、投稿、分 P、单 P 内章节。不要用 UP 主或频道名代填演奏者。
3. 涉及数据时，分别检查歌单记录、导入原件、受管下载、临时缓存。注意包名、签名、历史和同步格式的兼容，见[定制维护说明](CUSTOM_CLASSICAL.md)。
4. UI 文案同步维护中英文。文档改动请同时照看两个首页；有实机画面时按[截图约定](docs/screenshots/README.md)替换，不用效果图冒充已发布界面。

## 找到对应代码

| 改动 | 从哪里读起 |
| --- | --- |
| 搜索范围和音源选项 | [ClassicalSearchScope.kt](app/src/main/java/moe/ouom/neriplayer/data/search/ClassicalSearchScope.kt) · [ExploreScreen.kt](app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/ExploreScreen.kt) |
| B 站合集顺序及章节 | [BiliSearchQueue.kt](app/src/main/java/moe/ouom/neriplayer/core/classical/queue/BiliSearchQueue.kt) · [BiliPartChapters.kt](app/src/main/java/moe/ouom/neriplayer/core/api/bili/BiliPartChapters.kt) |
| 最近浏览、最近播放及离线架 | [HomeScreen.kt](app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/HomeScreen.kt) · [MovLibraryShelves.kt](app/src/main/java/moe/ouom/neriplayer/ui/screen/tab/MovLibraryShelves.kt) |
| 可选同步与本地数据 | [同步数据结构](app/src/main/java/moe/ouom/neriplayer/data/sync/model/SyncDataModels.kt) · [Room 数据库与迁移](app/src/main/java/moe/ouom/neriplayer/data/local/database/NeriUserDataDatabase.kt) |

## 验证与提交

- 说明怎样重现、期望与实际结果、测试过的版本及设备。区分「读过源码」「宿主机单测」「模拟器」「实机」，没有运行的检查直接注明。
- 原生 USB 修改另看 [host 门禁和实机边界](app/src/main/cpp/tests/usb/config/host-gate-contract.md)。不要把单测结果写成实机验证。
- 可在 [Mov. Pull Requests](https://github.com/restinnotes/Mov/pulls) 查重及提交变更，目标选 `classical-clean`。不要在公开材料里放账号、凭据、私有链接、原始个人日志或可识别的播放历史。

## 许可

保留原版权与第三方声明。项目根许可为 [GPL-3.0](LICENSE)；[Native 授权说明](app/src/main/cpp/README.md)有范围与例外，外部 Native 贡献不会仅因提交 PR 就自动授予其中的替代许可。更多见[来源与致谢](docs/provenance.md)。
