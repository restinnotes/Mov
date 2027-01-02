# Mov. 桌面端：Linux 真机验收

> **说明：** 当前 Linux 预览包由 CI 在 Ubuntu 24.04（`x86_64` / `arm64`）原生编译。Linux 桌面组合繁多（X11 / Wayland、GNOME / KDE / 平铺 WM、PipeWire / PulseAudio / ALSA），欢迎帮忙试跑以下任意几项，遇到问题请提 [Issue](https://github.com/restinnotes/Mov/issues) 或直接提 PR。

请用实际分发的 **`.deb` / `.rpm` / `.AppImage`** 测试，不要用 `pnpm tauri dev` 代替。

**记录：** 提交 / 安装包文件名及 SHA-256、发行版与版本、架构（`x86_64` / `arm64`）、桌面环境与会话类型（`echo $XDG_CURRENT_DESKTOP $XDG_SESSION_TYPE`）、音频后端（PipeWire / PulseAudio / ALSA）、GPU 驱动。每项记 `通过`、`失败（步骤 + 现象）` 或 `未测（原因）`。截图与日志请勿包含账号凭据或恢复码。

| 验什么 | 实际操作 | 通过标准 |
|---|---|---|
| 安装与桌面入口 | 核对 `SHA256SUMS.txt`；分别验证 `.deb`（`sudo apt install ./Mov-Linux-*.deb`）、`.rpm`（`sudo dnf install ./Mov-Linux-*.rpm`）或 `chmod +x Mov-Linux-*.AppImage && ./Mov-Linux-*.AppImage`。从应用启动器打开。 | 依赖解析正常，窗口正常渲染无白屏；应用图标在 GNOME Dash / KDE 任务栏正确归类到 Mov. 而非通用齿轮图标（`StartupWMClass=mov-desktop`）。 |
| 无边框窗口、拖动与缩放 | 分别在 X11 与 Wayland 下拖动顶栏空白处、双击/点击最大化与还原、拖动四边与四角调整窗口大小（含缩到最小尺寸 680×540）；展开播放页并切换全屏。 | 顶栏空白处可拖窗，按钮点击不拖窗；四边与四角缩放顺滑；最大化/全屏后边缘缩放热区不抢占右上角关闭按钮或滚动条点击。 |
| 快捷键与输入法 | 按 `Ctrl+K` 搜索、`Ctrl+F` 筛选、`Space` 播放/暂停、`Ctrl+←/→` 切歌、`Alt+←/→` 前进后退。在搜索框内用 fcitx5 / IBus 中文输入法选词、按空格、`Ctrl+A/C/V`；在弹窗和按钮焦点下再试。 | 快捷键在常规视图各触发一次；输入框与中文输入法候选态下不误触播放/切歌；弹窗打开时底层播放快捷键静默让位。 |
| 单实例与文件打开 | 彻底退出后，在文件管理器（Nautilus / Dolphin / Thunar）中右键音频文件「使用 Mov. 打开」，或命令行执行 `mov-desktop "/path/带空格与中文.flac"`；运行中再打开多个音频或将本地音频拖入主窗口。混入目录或非音频文件。 | 不会启动第二份播放进程，已有窗口被唤起；MP3、FLAC、WAV、Ogg、M4A 按顺序加入并起播；`file://` URI（`%U`）中的空格与中文正确解码；不支持的项有提示且不放弃其余有效项，不扫描整目录。 |
| 音频输出与热切换 | 用本地 WAV / FLAC 播放，在系统声音设置中切换输出设备（扬声器 / 蓝牙耳机 / USB DAC），播放中拔掉 USB 外设或重启 PipeWire（`systemctl --user restart pipewire`），再测系统睡眠唤醒。 | 切输出不断音或短暂平滑重建；拔掉外设/重启音频服务后不会误报曲终跳下一首，音频设备恢复后能继续在原位置播放；暂停中切设备不自行开播。 |
| MPRIS 与硬件媒体键 | 播放两首不同标题/封面的曲目并将 Mov. 最小化，用键盘媒体键、GNOME 通知栏/KDE 媒体控件及 `playerctl` 测试播放/暂停、停止、上下曲、拖动进度条、点击播放器卡片唤起窗口（`Raise`）。 | 一次按键仅触发一次动作；重启后恢复的队列在未手动点播前即可响应媒体键；标题、封面（含本地封面 `file://` URI 与 B 站分 P 更新）及进度同步准确；点击卡片可恢复聚焦主窗口。 |
| 文件管理器定位与外部卷 | 下载一首曲目，点击「打开所在目录」；在设置页点「打开日志目录」；尝试从 `/run/media/$USER/...` 或 `/mnt/...` 挂载的 U 盘扫描并播放本地音乐与封面。 | Nautilus / Dolphin / Thunar 优先通过 `FileManager1` 高亮定位目标文件，无 D-Bus 文件管理器时平滑回退 `xdg-open` 打开父目录；外接卷音频与封面可正常加载。 |
| 凭据与 Secret Service | 在 Release 包中登录音乐平台与 WebDAV，退出重开；测试登出后是否触发多余的 GNOME Keyring / KWallet 弹窗。若测试 Mov. 云账号恢复码，在有/无 Secret Service 守护进程环境下分别验证提示。 | 平台登录态与 WebDAV 密码走本机加密存储（基于 `/etc/machine-id` 或 `/var/lib/dbus/machine-id`，文件权限 `0600`），登出不弹出多余钥匙串框；无 Secret Service 环境时 Mov. 云凭据路径给出清晰错误而不损坏本地播放。 |
| 更新渠道 | 在「设置 → 关于」点击「检查更新」，记录在线（无 Linux 发布条目 / 有 Linux 发布条目）与离线时的表现。 | 无 Linux 发布时明确提示「当前平台暂无已发布版本信息」，离线不误报「已是最新」，绝不把 Windows `.exe` 或 macOS `.dmg` 当作 Linux 更新。 |
| WebKitGTK 渲染与主题 | 在跟随系统模式下切换桌面浅/深色主题，检查首页、探索、曲库、设置与全屏动态背景（WebGL）。如使用 NVIDIA 闭源驱动或虚拟机，分别记录默认启动与 `WEBKIT_DISABLE_DMABUF_RENDERER=0` 下的表现。 | 默认配置下无白屏、黑块、闪烁或滚动穿透；主题切换正常；长列表滚动与弹窗交互流畅。 |

### 快速核对安装包

```sh
sha256sum -c SHA256SUMS.txt

# 检查 .deb 元数据与内容
dpkg-deb -I Mov-Linux-x86_64.deb
dpkg-deb -c Mov-Linux-x86_64.deb | grep -E 'mov-desktop|\.desktop'

# 检查 .rpm 元数据与内容
rpm -qip Mov-Linux-x86_64.rpm
rpm -qpl Mov-Linux-x86_64.rpm | grep -E 'mov-desktop|\.desktop'

# 无 FUSE 环境也可运行或解包 AppImage
APPIMAGE_EXTRACT_AND_RUN=1 ./Mov-Linux-x86_64.AppImage --appimage-extract-and-run
```
