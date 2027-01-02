<p align="center">
  <img src="website/assets/icon.png" width="76" height="76" alt="">
</p>

<h1 align="center">Mov.</h1>

<p align="center">
  A player for classical music listeners. Mix local recordings and performances from different services in one playlist.
</p>

<p align="center">
  <strong><a href="https://mov-download.pages.dev/Mov.apk">Download for Android</a></strong> ·
  <strong><a href="https://mov-download.pages.dev/Mov-Setup.exe">Download for Windows</a></strong> ·
  <a href="https://github.com/restinnotes/Mov/releases/latest">GitHub Releases</a>
</p>

<p align="center">
  <a href="https://mov-download.pages.dev/en/">Website</a> ·
  <a href="https://mov-download.pages.dev/en/#film">Video tour</a> ·
  <a href="https://mov-download.pages.dev/help/en/guide.html">User guide</a> ·
  <a href="https://mov-download.pages.dev/help/en/features.html">All features</a> ·
  <a href="https://mov-download.pages.dev/help/en/faq.html">FAQ</a> ·
  <a href="README.md">中文</a>
</p>

<p align="center">
  <img src="website/assets/windows.webp" width="74%" alt="Windows queue with a local Beethoven sonata followed by three Bach recordings from Bilibili">
  <img src="website/assets/android.webp" width="24%" alt="Android playing Brahms’s First Symphony conducted by Furtwängler">
</p>

For **Android 9+ (arm64)** and **Windows 10 / 11 (x64, requires WebView2)**. [Download mirrors and checksums](https://mov-download.pages.dev/en/#download)

## One work, many performances

- **Search across languages.** Try *Cortot Chopin*. Mov. also looks for familiar Chinese names such as 科尔托 across Bilibili, NetEase Cloud Music, QQ Music and YouTube. Sort by relevance or group results by service.
- **Keep just the movements you want.** Play a multipart Bilibili concert in order, or pick a few movements to save alongside your own recordings.
- **Compare another performance.** Play a recording from search and your queue resumes when it ends. Smart playlists group recordings you’ve heard by work so you can find them again.
- **Pick up on another device.** Sign in to the same Mov. account on both devices and enable Auto Sync and Cross-device handoff. Select **Continue here** on Home to resume three seconds before you left off.

<details>
<summary>See search results, movement selection and smart playlists</summary>

#### Search across services and languages

![Search results for Alfred Cortot and 科尔托](website/assets/search.webp)

#### Choose movements from a concert

![Selecting several parts of a Bilibili concert for a playlist](website/assets/selection.webp)

#### Find recordings by work

![A smart playlist grouping recordings by work](website/assets/smart.webp)

</details>

## Accounts and privacy

You can listen without a Mov. account. Online playback depends on the service, your region and your account permissions. Cloud sync can share playlists, listening history and playback position across devices. Local audio files stay on the original device.

Anonymous listening statistics are preselected during first-time setup. You can uncheck the option then or turn it off and withdraw previously uploaded data under **Settings → About**.

[Accounts and sync](https://mov-download.pages.dev/help/en/advanced.html) · [Privacy and network access](https://mov-download.pages.dev/help/en/privacy.html) · [Report an issue](https://github.com/restinnotes/Mov/issues)

## Build from source

```sh
git clone --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov
```

**Android** requires JDK 17, Android SDK 37, NDK 27.0.12077973 and CMake 3.22.1. Run `./gradlew :app:assembleDebug` from the repository root, or `.\gradlew.bat :app:assembleDebug` on Windows. The APK is in `app/build/outputs/apk/debug/`.

**Windows** requires Node.js 20+, pnpm 9.15.9, Rust, Visual Studio C++ Build Tools and WebView2. Run these commands from the repository root to launch the desktop app.

```sh
cd desktop
pnpm install --frozen-lockfile
pnpm tauri dev
```

[Android development](CONTRIBUTING_EN.md) · [Desktop development](desktop/CONTRIBUTING_EN.md) · [Classical catalogue](tools/classical-catalog/README.md)

## License and acknowledgements

Mov. is derived from [NeriPlayer](https://github.com/cwuom/NeriPlayer) and [NeriPlayer-Desktop](https://github.com/cwuom/NeriPlayer-Desktop) and is distributed under the [GPL-3.0 license](LICENSE).
