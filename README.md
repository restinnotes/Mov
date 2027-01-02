<p align="center">
  <img src="website/assets/icon.png" width="76" height="76" alt="">
</p>

<h1 align="center">Mov.</h1>

<p align="center">
  给古典乐迷的播放器。把本地录音和不同平台的演奏版本放进同一张歌单。
</p>

<p align="center">
  <strong><a href="https://mov-download.pages.dev/Mov.apk">下载 Android 版</a></strong> ·
  <strong><a href="https://mov-download.pages.dev/Mov-Setup.exe">下载 Windows 版</a></strong> ·
  <a href="https://github.com/restinnotes/Mov/releases/latest">GitHub Releases</a>
</p>

<p align="center">
  <a href="https://mov-download.pages.dev/">官网</a> ·
  <a href="https://mov-download.pages.dev/#film">演示视频</a> ·
  <a href="https://mov-download.pages.dev/help/guide.html">使用指南</a> ·
  <a href="https://mov-download.pages.dev/help/features.html">功能一览</a> ·
  <a href="https://mov-download.pages.dev/help/faq.html">常见问题</a> ·
  <a href="README_EN.md">English</a>
</p>

<p align="center">
  <img src="website/assets/windows.webp" width="74%" alt="Windows 播放队列里，本地的贝多芬奏鸣曲之后是 B 站的三段巴赫录音">
  <img src="website/assets/android.webp" width="24%" alt="Android 正在播放富特文格勒指挥的勃拉姆斯第一交响曲">
</p>

支持 **Android 9 及以上（arm64）** 和 **Windows 10 / 11（x64，需 WebView2）**。[备用下载与文件校验](https://mov-download.pages.dev/#download)

## 找一部作品，听不同的演奏

- **用中文搜外文录音。** 试试输入「科尔托 肖邦」。Mov. 会把 Alfred Cortot 等外文写法也带上，一次搜索 B 站、网易云音乐、QQ 音乐和 YouTube。结果可以按相关度排列，也可以按平台分组。
- **只收喜欢的乐章。** 遇到分成多段的 B 站音乐会，可以按原顺序听完全场，也可以只勾选其中几个乐章，和本地录音放进同一张歌单。
- **随时插播另一版。** 从搜索结果点播一首，听完自动回到原来的队列。想再找听过的版本，可以在智能歌单里按作品查看。
- **换台设备接着听。** 手机和电脑登录同一个 Mov. 账号，开启自动同步和跨设备续听。换设备后，在首页点「在此继续」，从上次停下的地方往前 3 秒开始播放。

<details>
<summary>查看聚合搜索、乐章选择和智能歌单截图</summary>

#### 同时搜索「科尔托」和 Alfred Cortot

![科尔托与 Alfred Cortot 的聚合搜索结果](website/assets/search.webp)

#### 从一场音乐会中选择乐章

![勾选多个分 P 加入歌单](website/assets/selection.webp)

#### 按作品找回听过的版本

![智能歌单按作品整理录音](website/assets/smart.webp)

</details>

## 账号与隐私

听歌无需注册 Mov. 账号。在线录音能否播放取决于原平台、地区和账号权限。开启云同步后，歌单、收听记录和播放进度可以跨设备同步，本地音频文件留在原设备上。

新用户首次设置时，匿名收听统计默认勾选。可以当场取消，也可以在「设置 → 关于」里关闭并撤回已上传的数据。

[账号与同步](https://mov-download.pages.dev/help/advanced.html) · [隐私与联网说明](https://mov-download.pages.dev/help/privacy.html) · [反馈问题](https://github.com/restinnotes/Mov/issues)

## 从源码运行

```sh
git clone --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov
```

**Android**　安装 JDK 17、Android SDK 37、NDK 27.0.12077973 和 CMake 3.22.1。在项目根目录运行 `./gradlew :app:assembleDebug`（Windows 用 `.\gradlew.bat :app:assembleDebug`），APK 位于 `app/build/outputs/apk/debug/`。

**Windows**　安装 Node.js 20 或更高版本、pnpm 9.15.9、Rust、Visual Studio C++ 生成工具和 WebView2。在项目根目录执行以下命令即可启动桌面端。

```sh
cd desktop
pnpm install --frozen-lockfile
pnpm tauri dev
```

[Android 开发指南](CONTRIBUTING.md) · [桌面端开发指南](desktop/CONTRIBUTING.md) · [古典音乐曲库](tools/classical-catalog/README.md)

## 许可与致谢

Mov. 基于 [NeriPlayer](https://github.com/cwuom/NeriPlayer) 和 [NeriPlayer-Desktop](https://github.com/cwuom/NeriPlayer-Desktop) 开发，采用 [GPL-3.0](LICENSE) 许可。
