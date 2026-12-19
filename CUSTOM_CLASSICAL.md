# Mov. 定制与兼容说明

这是 `classical-clean` 当前的维护入口。如想了解怎么搜、怎么听，请看[使用指南](docs/guide/listening.md)。

## 现在维护什么

Mov. 独立维护一个 Android 应用；当前 Gradle 配置没有 `official` / `classical` 两套 product flavor。代码里仍有 `ClassicalLowPower` 和 `BuildConfig.CLASSICAL_LOW_POWER`，后者在本构建固定为 `true`。这些名字不是让用户选择版本的开关。不要照历史资料运行旧 flavor 的 Gradle 任务。

- [构建、测试、打包](docs/maintainers/build-and-release.md)；配置以 [app/build.gradle.kts](app/build.gradle.kts) 为准。
- 手机竖屏的中央播放页负责听，左页展示来源资料，右页呈现队列。B 站合集、分 P、单 P 内章节是三个层级，不能互相替代。左页只在当前分 P 有已发布的章节时显示「章节」；点章节或简介、评论中的时间戳会从该处播放，普通进度栏拖动不改变暂停状态。横屏通过「更多 → 作品与评论」打开来源页。
- 古典模式关闭歌词、高开销动态背景等路径；这描述的是取舍，不代表在所有设备上更省电、音质更高或网络更快。见 [ClassicalLowPower](app/src/main/java/moe/ouom/neriplayer/core/classical/ClassicalLowPower.kt)。
- 收藏、导入音频、下载和临时缓存是不同状态。涉及媒体库的改动，不应把文件存在等同于已收藏，或把听过等同于已下载。

## 不能随着品牌更名的标识

保留安装 ID `moe.ouom.neriplayer.classical`、代码命名空间、既有数据库和偏好键、同步文件名、数据目录及深链。发布版覆盖旧安装时还需要匹配签名和符合 Android 的升级条件，不能建议换签用户靠卸载解决冲突。改涉及账号或数据的行为前，先验证原版本到新版本的升级路径。

## 版本边界

已合并的源码、打开的 PR、已发布 APK 是三件事。版本说明须指向具体标签或发布附件，不能把历史 AI 实验、未合并的功能或某个设备上的表现写成当前用户的默认体验。构建端仍须保留上游版权、第三方和 Native 的独立声明，见[来源与许可](docs/provenance.md)。

[原始定制文档与审计记录](docs/archive/README.md) · [品牌标识与兼容背景](docs/MOV_BRANDING.md)
