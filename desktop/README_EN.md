[English](./README_EN.md) | [中文](./README.md)

<h1 align="center">Mov. Desktop</h1>

<p align="center"><img src="app-icon.png" width="128" alt="Mov."></p>

<p align="center">
  Mov. Desktop is a classical music player for Windows (with experimental macOS and Linux previews) built with Tauri 2, Vue 3, and Rust. Playlists, listening stats, and cross-device handoff stay in sync with Mov. for Android.
</p>

<p align="center">
  <strong><a href="https://mov-download.pages.dev/Mov-Setup.exe">Download for Windows</a></strong> ·
  <a href="https://github.com/restinnotes/Mov/releases/latest">GitHub Releases</a> ·
  <a href="https://mov-download.pages.dev/help/en/guide.html">User Guide</a> ·
  <a href="https://mov-download.pages.dev/help/en/features.html">All Features</a> ·
  <a href="https://mov-download.pages.dev/help/en/privacy.html">Privacy &amp; Network</a>
</p>

> [!NOTE]
> Mov. Desktop does not host music or distribute media files. Online search, streaming, and downloads connect directly to each music platform under your own platform permissions. See the [User Guide](../docs/MOV_GUIDE_EN.md) and [All Features](../docs/MOV_FEATURES_EN.md) for full documentation.

## Architecture

```text
Mov. Desktop (Tauri 2)
├── Frontend (Vue 3 + Pinia + TypeScript + Vite)
│   └── UI, classical catalog views & AI Organize, persistent Queue/Info side panel, global shortcuts
└── Backend (Rust)
    ├── Audio engine: cpal output + symphonia decode + auto loudness normalization / per-track boost + output hot-switching
    ├── Sources: Bilibili / NetEase Cloud Music / QQ Music / YouTube + local folder scanning
    ├── Sync & security: Mov. Cloud (password-derived E2EE), encrypted platform session sync, cross-device handoff, WebDAV / GitHub 3-way merge
    └── OS integration: SMTC / MPRIS media session, media keys, single-instance lock, local logs & crash reports
```

The frontend never calls music platforms directly—all network requests, request signing, local storage, and encrypted sync run in the Rust process.

## Keyboard Shortcuts

Shortcuts automatically stand down while typing, during IME composition, or when a modal dialog is open (replace `Ctrl` with `⌘` on macOS).

| Shortcut | Action |
| --- | --- |
| `Space` | Play / pause |
| `↑` / `↓` | Expand / collapse Now Playing |
| `Ctrl` + `←` / `→` | Previous / next track |
| `Alt` + `←` / `→` | Navigate back / forward |
| `Ctrl` + `F` | Filter current page / search Queue |
| `Ctrl` + `K` | Global search |
| `Esc` | Exit input / close dialogs or Now Playing |

## Android Interoperability

- **Mov. Cloud Sync**: Newly registered accounts enable password-derived end-to-end encryption (`Argon2id` + `HKDF-SHA256`) by default, syncing playlists, history, cross-device handoff, and optional encrypted platform sign-ins.
- **Self-Hosted Sync**: WebDAV (Jianguoyun, Alist, etc.) and private GitHub repository sync use three-way merge with ProtoBuf fields aligned 1:1 with Android's `SyncDataModels.kt`.
- **Listen Together**: Connects to the same Cloudflare Workers backend ([np-submodule/NeriPlayer-LTW](../np-submodule/NeriPlayer-LTW)) for real-time shared rooms with Android.
- **Platform Differences**: Android includes mobile-specific features such as USB DAC exclusive output and home widgets; Windows adds the persistent side panel, global shortcuts, drag-and-drop to playlists, output device hot-switching, and customizable download folders/naming. See [All Features](../docs/MOV_FEATURES_EN.md) for the full comparison.

## Building from Source

Prerequisites: **Node.js 20+**, **pnpm 9.15.9**, **Rust 1.95.0** (pinned in `rust-toolchain.toml`):

- **Windows**: Visual Studio C++ Build Tools and WebView2 Runtime
- **macOS**: Xcode Command Line Tools (experimental build, ad-hoc signed, untested on real hardware)
- **Linux** (Debian / Ubuntu 24.04+, experimental `.deb` / `.rpm` / `.AppImage` builds):
  ```bash
  sudo apt-get install -y build-essential pkg-config libwebkit2gtk-4.1-dev \
    libayatana-appindicator3-dev librsvg2-dev patchelf libasound2-dev \
    libdbus-1-dev libssl-dev libxdo-dev rpm file squashfs-tools
  ```
  > On Ubuntu 22.04 / Debian 12, use `libappindicator3-dev` if `libayatana-appindicator3-dev` is unavailable. On Ubuntu 24.04, set `NO_STRIP=true` when bundling AppImage to avoid `linuxdeploy` strip errors on `.relr.dyn`. See [docs/LINUX-SMOKE.md](../docs/LINUX-SMOKE.md) for the Linux acceptance checklist.

```bash
git clone --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov/desktop
pnpm install --frozen-lockfile
pnpm tauri dev      # Development mode (Vite + Rust)
pnpm tauri build    # Production bundle in src-tauri/target/release/bundle/
```

Before contributing, please read [CONTRIBUTING_EN.md](./CONTRIBUTING_EN.md) and [CODE_OF_CONDUCT.md](./CODE_OF_CONDUCT.md).

## Bug Reports & Diagnostics

- Open **Settings → About** to view build info and export local diagnostics; click the version number **7 times** to unlock Developer Mode.
- Please include OS version, app version, reproduction steps, and relevant logs when filing [GitHub Issues](https://github.com/restinnotes/Mov/issues).

## Acknowledgements & License

Mov. Desktop is derived from [NeriPlayer-Desktop](https://github.com/cwuom/NeriPlayer-Desktop) and is licensed under the **MIT** License (see [LICENSE](./LICENSE)). The Android app in the root repository is licensed under GPL-3.0; submodules keep their respective licenses.
