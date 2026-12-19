# Mov.

**Mov. 是为古典乐迷做的一站式流媒体播放器，运行在 Android 上。** 在同一个应用里找不同平台上的录音，按原来的顺序听一套合集，再回到上次听的那一轨。

[下载](https://github.com/restinnotes/Mov/releases) · [安装与升级](docs/guide/install.md) · [使用指南](docs/guide/listening.md) · [文档](docs/README.md) · [English](README_EN.md)

> **安装前先看版本。** 本页介绍 `classical-clean` 开发分支。截至 2026-12-19，最新公开 APK 仍是 [9 月 22 日的 NeriClassical](https://github.com/restinnotes/Mov/releases/tag/NeriClassical-c6075fa7.09221307)；它不含下文所有界面和功能。

<img src="docs/screenshots/01-player-portrait.png" alt="Mov. 竖屏播放页：封面下方是当前录音的标题、进度和播放控制。" width="340">

### 从想听的录音开始

在「探索」搜作品名、作品号或演奏者。默认搜 B 站；切到「聚合」，可以一起查 B 站、网易云音乐和已启用的 YouTube。结果按来源分开：两个同名条目不一定是同一次演奏。

### 从舒曼开始听，肖邦还在它前面

假如一套科尔托录音按肖邦、舒曼的顺序编排，从搜索点开舒曼，先听到的就是舒曼。只要 B 站返回了合集顺序，打开队列，肖邦仍排在它前面。一个投稿分成几段时，每个分 P 都可以单独选；原站如果还为某个分 P 标了章节，打开「作品」页，点章节就从那里播放。

<img src="docs/screenshots/03-collection-queue.png" alt="B 站合集队列：当前播放项保留在发布者编排的位置，前后还有其他曲目。" width="340">

### 把喜欢的留下，下次接着听

点心形把当前曲目加入「我喜欢的音乐」，长按可以另选歌单。首页「最近浏览」适合找回翻过的投稿；B 站多 P 投稿可从「最近播放」回到上次听的分 P。要找手机上确实能播放的文件，去媒体库的「离线」：导入的音频和已完成的下载都在这里，听过的缓存不算下载。

Mov. 不自建曲库。能搜到不等于能完整播放或下载，具体取决于来源、账号、地区和作品授权。[各来源与离线说明](docs/guide/library-and-sources.md)

### 关于 Mov.

Mov. 取自 *movement*（乐章）。项目从 [NeriPlayer](https://github.com/cwuom/NeriPlayer) 演进而来，现独立维护，保留原作者版权声明及 [GPL-3.0 许可证](LICENSE)。见[来源与致谢](docs/provenance.md)；开发与构建请看[贡献指南](CONTRIBUTING.md)。
