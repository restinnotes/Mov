[English](./README_EN.md) | [中文](./README.md)

<h1 align="center">Mov. Desktop</h1>

<p align="center"><img src="app-icon.png" width="128" alt="Mov."></p>

<p align="center">
  Mov. 桌面端是面向古典乐迷的桌面播放器（主维护 Windows，macOS 与 Linux 提供实验性预览版），基于 Tauri 2、Vue 3 与 Rust 构建，与 Mov. Android 端共用歌单、收听统计与跨设备续听。
</p>

<p align="center">
  <strong><a href="https://mov-download.pages.dev/Mov-Setup.exe">下载 Windows 版</a></strong> ·
  <a href="https://github.com/restinnotes/Mov/releases/latest">GitHub Releases</a> ·
  <a href="https://mov-download.pages.dev/help/guide.html">使用指南</a> ·
  <a href="https://mov-download.pages.dev/help/features.html">功能一览</a> ·
  <a href="https://mov-download.pages.dev/help/privacy.html">隐私与联网</a>
</p>

> [!NOTE]
> Mov. Desktop 不托管曲库或分发媒体文件。在线曲目的搜索、播放与下载均直连对应音乐平台，会员或地区受限内容遵循原平台权限。完整功能与操作说明见 [使用指南](../docs/MOV_GUIDE.md) 与 [功能一览](../docs/MOV_FEATURES.md)。

## 架构概览

```text
Mov. Desktop (Tauri 2)
├── 前端 (Vue 3 + Pinia + TypeScript + Vite)
│   └── 界面、古典曲目展示与整理、右侧常驻队列/简介栏、全局快捷键
└── 后端 (Rust)
    ├── 音频引擎：cpal 输出 + symphonia 解码 + 自动响度均衡 / 单曲增强 + 输出设备热切换
    ├── 平台接入：Bilibili / 网易云音乐 / QQ 音乐 / YouTube + 本地目录扫描
    ├── 同步与安全：Mov. 云同步（密码派生端到端加密）、加密同步平台登录态、跨设备续听、WebDAV / GitHub 三路合并
    └── 系统集成：SMTC / MPRIS 媒体会话、系统媒体键、单实例保护、本地日志与崩溃报告
```

前端不直接请求任何音乐平台；所有网络请求、平台签名、本地文件读写和加密同步均在 Rust 进程中完成。

## 键盘快捷键

输入框聚焦、中文输入法候选态或弹窗打开时自动让位，不会误触（macOS 下将 `Ctrl` 替换为 `⌘`）。

| 按键 | 作用 |
| --- | --- |
| `Space` | 播放 / 暂停 |
| `↑` / `↓` | 展开 / 收起播放页 |
| `Ctrl` + `←` / `→` | 上一首 / 下一首 |
| `Alt` + `←` / `→` | 返回上一页 / 前进一页 |
| `Ctrl` + `F` | 页内筛选 / 队列搜索 |
| `Ctrl` + `K` | 全局搜索 |
| `Esc` | 退出输入 / 分层关闭弹窗或播放页 |

## 与 Android 端互通

- **Mov. 云同步**：新注册账号默认使用账号密码本地派生密钥端到端加密（`Argon2id` + `HKDF-SHA256`），支持同步歌单、听歌记录、跨设备续听，以及加密同步音乐平台登录态。
- **自建同步**：同样支持 WebDAV（坚果云 / Alist 等）和 GitHub 私有仓库三路合并，ProtoBuf 字段与 Android `SyncDataModels.kt` 逐一对齐。
- **一起听**：与 Android 端连接同一套 Cloudflare Workers 服务端（[np-submodule/NeriPlayer-LTW](../np-submodule/NeriPlayer-LTW)），可跨端同房。
- **双端差异**：Android 独有 USB DAC 独占输出、桌面小组件等移动能力；桌面端独有右侧常驻栏、全局快捷键、拖拽进左侧歌单、音频输出热切换、自定义下载目录与命名等。完整对照见 [功能一览](../docs/MOV_FEATURES.md)。

## 本地构建

前置要求：**Node.js 20+**、**pnpm 9.15.9**、**Rust 1.95.0**（见 `rust-toolchain.toml`）：

- **Windows**：Visual Studio C++ 生成工具、WebView2 运行时
- **macOS**：Xcode Command Line Tools（实验性构建，ad-hoc 签名、未经真机测试）
- **Linux**（Debian / Ubuntu 24.04+，实验性构建，支持 `.deb` / `.rpm` / `.AppImage`）：
  ```bash
  sudo apt-get install -y build-essential pkg-config libwebkit2gtk-4.1-dev \
    libayatana-appindicator3-dev librsvg2-dev patchelf libasound2-dev \
    libdbus-1-dev libssl-dev libxdo-dev rpm file squashfs-tools
  ```
  > Ubuntu 22.04 / Debian 12 如无 `libayatana-appindicator3-dev`，可改用 `libappindicator3-dev`。打包 AppImage 若在 Ubuntu 24.04 遇到 `linuxdeploy` strip 报错，请设置 `NO_STRIP=true`。真机验收清单见 [docs/LINUX-SMOKE.md](../docs/LINUX-SMOKE.md)。

```bash
git clone --recurse-submodules https://github.com/restinnotes/Mov.git
cd Mov/desktop
pnpm install --frozen-lockfile
pnpm tauri dev      # 开发运行（Vite + Rust）
pnpm tauri build    # 生产打包，产物位于 src-tauri/target/release/bundle/
```

贡献代码前请阅读 [CONTRIBUTING.md](./CONTRIBUTING.md) 与 [CODE_OF_CONDUCT.md](./CODE_OF_CONDUCT.md)。

## 反馈与调试

- 在「设置 → 关于」可查看版本并导出本地诊断信息；连续点击版本号 **7 次** 可开启开发者模式。
- 请在 [GitHub Issues](https://github.com/restinnotes/Mov/issues) 附上系统版本、应用版本、复现步骤与关键日志。

## 鸣谢与许可

Mov. Desktop 基于 [NeriPlayer-Desktop](https://github.com/cwuom/NeriPlayer-Desktop) 开发，本目录采用 **MIT** 许可（详见 [LICENSE](./LICENSE)）；根仓库 Android 端采用 GPL-3.0，子模块遵循各自许可。
