# 安装、升级与备份

[返回 Mov.](../../README.md) · [第一次使用](listening.md)

## 安装已发布的版本

1. 打开 [restinnotes/Mov 的 Releases](https://github.com/restinnotes/Mov/releases)，先读发布说明，再到 **Assets** 下载 APK。不要下载 “Source code” 压缩包当安装包，也不要把 [NeriPlayer](https://github.com/cwuom/NeriPlayer) 的安装包当作 Mov.。
2. 若同一版本发布多种 ABI，选发布说明列出的设备架构。当前源码的最低要求是 Android 9（API 28）；是否能装还以选定 APK 的要求为准。
3. 打开下载完成的 APK，按 Android 的安装提示操作。如果系统提示签名或版本不匹配，先核对下载来源和当前安装，不要为了装上而关闭安全检查或卸载旧版。

截至 2026-12-19，最新公开附件仍是 [9 月 22 日发布的 NeriClassical](https://github.com/restinnotes/Mov/releases/tag/NeriClassical-c6075fa7.09221307)。本仓库的开发分支不是公开 APK；需要测试开发版时，按[源码构建说明](../maintainers/build-and-release.md)准备自己的测试包。

## 从旧版覆盖升级

目前 Mov. 保留旧 Classical 构建的安装 ID `moe.ouom.neriplayer.classical`。正常覆盖升级需要同一安装 ID、兼容的签名，以及不低于旧版的版本号（version code）。来自不同签名的调试、自编译或上游 APK 不应替换你正在用的版本。[Android 的更新规则](https://developer.android.com/google/play/app-updates#how-android-handles-app-updates)

先备份重要歌单和音频，再直接安装同一发布来源提供、满足升级条件的新版。不需要为了换名称先卸载旧版。平台自己的登录过期时，升级后仍可能需要重新认证。

## 换手机前，先分清三种数据

| 你要带走什么 | 应该做什么 |
| --- | --- |
| Mov. 歌单 | 到「设置 → 备份与恢复 → 本地备份」导出歌单，并把备份文件保存到新手机能访问的位置。 |
| 应用配置或同步设置 | 在「本地备份」选择配置导出，注意导出的文件**可能含登录凭据、Token 或同步密码**，只在自己控制的设备间传输，不要随日志或截图公开。 |
| 导入的文件和下载音频 | 音频本身不在歌单或同步记录里。保留本机音频的原件，换机后重新导入；仍有内容权限时，也可按需重新下载。 |

GitHub 和 WebDAV 同步都是可选的，在「设置 → 备份与恢复」里配置。它们同步受支持的歌单、收藏、播放历史和统计等记录，不同步媒体文件。若使用 GitHub，选自己控制的**私有**仓库；WebDAV 同样用只有自己信任的地址。先用「立即同步」确认结果，再决定是否自动同步。

流媒体搜索、登录和播放会访问对应平台；它们仍按各自服务规则处理访问和账号数据。不登录即可试用公开搜索或导入本机音频；个人歌单和某些录音则需要对应平台账号或权益。[不同音源的区别](library-and-sources.md)
