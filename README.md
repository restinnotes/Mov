# Mov.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="icon/mov-dark.png">
  <img src="icon/mov-light.png" width="160" alt="Mov.">
</picture>

面向古典乐迷的 Android 播放器。把 B 站、网易云和 YouTube 的录音聚到一起搜，按原站合集和分 P 顺着听，也支持本地音频。

**[下载 APK](https://github.com/restinnotes/Mov/releases/download/NeriClassical-c6075fa7.09221307/NeriClassical-c6075fa7.09221307-classical.apk)** · [Release 说明](https://github.com/restinnotes/Mov/releases/tag/NeriClassical-c6075fa7.09221307)

> 目前公开 Release 仍是 `2026-09-22` 的 NeriClassical 包（Android 9+，11.1 MB）；以下截图拍自 `classical-clean` 最新分支。

## 界面一览

### 播放页
打开就听，界面只留封面、标题、进度和控制按钮；红心点按喜欢，长按收藏到歌单。

<img src="docs/screenshots/01-player.png" width="320" alt="Mov. 竖屏播放页">

### 首页接着听
「最近浏览」和「最近播放」分开排，B 站多 P 投稿和本地音频一眼能分清，回来就能续上。

<img src="docs/screenshots/04-home.png" width="320" alt="Mov. 首页最近浏览与最近播放">

### 多平台聚合搜索
不用先想好去哪个平台，在「探索」切到「聚合」，B 站、网易云和 YouTube 的结果分开列出来。

<img src="docs/screenshots/05-search.png" width="320" alt="Mov. 聚合搜索结果">

### 按作品和分 P 排队列
播放页向左滑就是队列，按作品分组、保留分 P 顺序，右上角支持定位当前曲目、排序和一键清空。

<img src="docs/screenshots/02-queue.png" width="320" alt="Mov. 播放列表按作品与分 P 分组">

### 原站简介就在左边
播放页向右滑看 B 站原稿的标题、章节和简介，核对录音版本和乐章时间不用切回原 App。

<img src="docs/screenshots/03-source.png" width="320" alt="Mov. 左侧作品简介页">

## 安装与覆盖升级

Mov. 沿用安装 ID `moe.ouom.neriplayer.classical`，同签名的新版可以直接覆盖安装，不用卸载，歌单、历史和设置都会保留。

## 自行构建

需要 JDK 17 和 Android SDK：

```powershell
git clone --branch classical-clean --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov
.\gradlew.bat :app:assembleDebug
```

配置签名后运行 `.\gradlew.bat :app:assembleRelease` 可打发布包，输出在 `app/build/outputs/apk/release/`。

## 来源与许可

Mov. 基于 [NeriPlayer](https://github.com/cwuom/NeriPlayer) 演进，现已独立维护，保留原版权声明与 [GPL-3.0](LICENSE) 许可。

- [定制与维护说明](CUSTOM_CLASSICAL.md)
- [上游 README 存档](docs/UPSTREAM_README.md)
