# 隐私与联网

Mov. 直接连接各音乐平台，没有接入任何第三方统计或崩溃上报 SDK；云同步和匿名统计都可以各自关闭。安装包校验值与源码见 [版本与源代码](https://mov-download.pages.dev/license.html)。

## 常见问题 {#questions}

### 我的音乐平台登录态会上传吗？

普通云同步**不会**上传任何音乐平台的 Cookie 或登录凭据，它们只留在你当前设备上。

如果你开启了端到端加密，并**主动勾选**了平台登录态同步（YouTube 默认不勾），凭据会先在本机用 `AES-256-GCM` 加密，再传到 `/v1/credentials/{provider}`，服务端无法解密；旧设备不用了，可以在「已登录设备」里随时撤销。

> 手动「导出完整配置」会包含登录态和密钥，只供自己换机使用，千万不要发给别人。

### 开发者能看到我听了什么吗？

取决于你开了哪些开关：

- **都不开**：所有歌单和听歌记录只存在本机（播在线歌曲时仍会直接向对应音乐平台请求音频）。
- **开启普通（未加密）同步**：服务端技术上能读到同步上去的歌单、听歌记录和续听进度，但不含平台 Cookie。
- **开启端到端加密同步**：内容全部先在本机用 `AES-256-GCM` 加密，服务端看不到你听了什么（新注册账号默认使用 `Argon2id` + `HKDF-SHA256` 在本机派生认证与加密密钥，原始密码永不上传；服务端仍能看到账号名、密钥指纹、同步时间与数据包大小）。
::: only android
- **开放统计**：首次新手引导中对新用户默认勾选（直接跳过或老版本升级不会自动开启）。每 6 小时用独立随机凭据上传日期、平台、在线曲目 ID（B 站 BV 号及分 P cid、YouTube videoId、网易云歌曲 ID、QQ 音乐 songmid）、标准曲库 ID、实听时长和次数，用于社区推荐与改善识别；不传账号名、歌单、原标题或本地文件/路径，且至少满 10 台不同设备才参与汇总。随时可在「设置 → 关于 → 开放统计」关闭并一键撤回已上传的数据。
:::
::: only windows
- **参与社区收听统计**：首次新手引导中对新用户默认勾选（直接跳过或老版本升级不会自动开启）。每 6 小时用独立随机凭据上传日期、平台、在线曲目 ID（B 站 BV 号及分 P cid、YouTube videoId、网易云歌曲 ID、QQ 音乐 songmid）、标准曲库 ID、实听时长和次数，用于社区推荐与改善识别；不传账号名、歌单、原标题或本地文件/路径，且至少满 10 台不同设备才参与汇总。随时可在「设置 → 关于 → 参与社区收听统计」关闭并一键撤回已上传的数据。
:::
::: web
- **匿名收听统计**（Android 叫「开放统计」，Windows 叫「参与社区收听统计」）：首次新手引导中对新用户默认勾选（直接跳过或老版本升级不会自动开启）。每 6 小时用独立随机凭据上传日期、平台、在线曲目 ID（B 站 BV 号及分 P cid、YouTube videoId、网易云歌曲 ID、QQ 音乐 songmid）、标准曲库 ID、实听时长和次数，用于社区推荐与改善识别；不传账号名、歌单、原标题或本地文件/路径，且至少满 10 台不同设备才参与汇总。随时可在「设置 → 关于」里关闭并一键撤回已上传的数据。
:::

### 软件停更或崩溃了怎么办？

歌单和记录都保存在本机，平时可以随时导出 JSON 歌单留底。Mov. 没有集成 Firebase、Sentry、友盟、Bugly 等统计或崩溃上报 SDK；发生崩溃时日志只会写在本机，只有你自己手动导出发送时才会离开设备。

## 联网清单 {#network}

| 操作 | 目标 | 内容 |
| --- | --- | --- |
| 本地播放 / 统计 / 识别 | 本机 | 不联网（开启同步时参与同步） |
| 搜歌 / 动态 / 播歌 | B 站、网易云、QQ、YouTube | 搜索词、曲目 ID 与平台凭据 |
| 查询会员状态 | QQ、网易云 | 用于折叠受限结果 |
| 登录 Mov. 账号 | `mov-cloud-sync.restinnotes.workers.dev` | 用户名、认证派生密钥（新版原始密码不上传）、通用设备类型 |
| 同步歌单与记录 | `mov-cloud-sync.restinnotes.workers.dev` | 歌单、记录、统计、随机设备号（不含音频与 Cookie） |
| 跨设备续听 | `.../v1/playback` | 在线曲目、封面链接、进度、倍速、随机设备与会话号 |
| 加密绑定登录态 | `.../v1/credentials`、`/v1/devices` | 凭据密文、密钥指纹、设备列表与临时公钥 |
| WebDAV / GitHub 同步 | 用户自填 | 同歌单数据（仓库请设私有） |
| 检查更新 | `mov-download.pages.dev/update.json` | 公开版本清单（可关） |
::: web
| 开放统计 / 参与社区收听统计 | `.../v1/open-stats` | 日期、平台、在线曲目 ID、标准 ID、时长次数、随机凭据（不含本地文件） |
:::
::: only android
| 开放统计 | `.../v1/open-stats` | 日期、平台、在线曲目 ID、标准 ID、时长次数、随机凭据（不含本地文件） |
:::
::: only windows
| 参与社区收听统计 | `.../v1/open-stats` | 日期、平台、在线曲目 ID、标准 ID、时长次数、随机凭据（不含本地文件） |
:::

::: android
## Android 权限 {#permissions}

不申请相机、麦克风、定位或通讯录权限：

| 权限 | 用途 |
| --- | --- |
| 联网 / 网络状态 | 播歌、同步、断网恢复 |
| 前台媒体 / 通知 | 锁屏播放与控制条 |
| 唤醒 / 忽略电池优化 | 防止熄屏长曲目被杀后台 |
| 蓝牙 / 修改音频 | 耳机控制与 USB 解码器 |
| 读取音频 / 存储 | 本地音乐与离线下载 |
| 振动 | 按键触感（可关） |
| 开机广播 | WorkManager 恢复后台同步，不弹窗 |
:::

## 自行核验 {#verify}

::: windows
### 校验安装包

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Mov-Setup.exe | Format-List Path, Hash
Get-AuthenticodeSignature -LiteralPath .\Mov-Setup.exe | Select-Object Status
```

未买商业签名，第二行返回 `NotSigned`。
:::

::: android
### 校验签名与权限

```text
apksigner verify --print-certs Mov.apk
aapt dump permissions Mov.apk
```

证书 SHA-256：`c3b3f522f1666f99e03d1c15eb8fbb1773e089fb4787005f9fce51bbce7d985c`
:::

### 关键源码

::: web
| 核查项 | Android (`app/`) | Windows / 服务端 (`desktop/`) |
| --- | --- | --- |
| 登录与开关 | `data/sync/webdav/MovCloudAuthClient.kt`<br>`ui/viewmodel/WebDavSyncViewModel.kt` | `src-tauri/src/commands/sync_cmd.rs`<br>`src/stores/sync.ts` |
| 同步字段 | `data/sync/model/SyncDataModels.kt` | `src-tauri/src/sync/manager.rs` |
| 加密绑定 | `data/sync/webdav/MovAccountBinding.kt`<br>`data/sync/webdav/MovEnvelope.kt`<br>`data/sync/webdav/MovPasswordE2ee.kt` | `src-tauri/src/sync/account_binding.rs`<br>`src-tauri/src/sync/argon2id.rs`<br>`src/stores/accountBinding.ts`<br>`cloud-sync/src/credentials.ts` |
| 跨设备续听 | `data/sync/webdav/MovPlayback.kt` | `src/stores/handoff.ts`<br>`src-tauri/src/commands/sync_cmd.rs` |
| 本地崩溃日志 | `util/crash/CrashReportStore.kt`<br>`activity/MainActivity.kt` | `src-tauri/src/logging/mod.rs` |
:::

::: only android
| 核查项 | 路径（`app/`） |
| --- | --- |
| 登录与开关 | `data/sync/webdav/MovCloudAuthClient.kt`<br>`ui/viewmodel/WebDavSyncViewModel.kt` |
| 同步字段 | `data/sync/model/SyncDataModels.kt` |
| 加密绑定 | `data/sync/webdav/MovAccountBinding.kt`<br>`data/sync/webdav/MovEnvelope.kt`<br>`data/sync/webdav/MovPasswordE2ee.kt` |
| 跨设备续听 | `data/sync/webdav/MovPlayback.kt` |
| 本地崩溃日志 | `util/crash/CrashReportStore.kt`<br>`activity/MainActivity.kt` |
:::

::: only windows
| 核查项 | 路径（`desktop/`） |
| --- | --- |
| 登录与开关 | `src-tauri/src/commands/sync_cmd.rs`<br>`src/stores/sync.ts` |
| 同步字段 | `src-tauri/src/sync/manager.rs` |
| 加密绑定 | `src-tauri/src/sync/account_binding.rs`<br>`src-tauri/src/sync/argon2id.rs`<br>`src/stores/accountBinding.ts`<br>`cloud-sync/src/credentials.ts` |
| 跨设备续听 | `src/stores/handoff.ts`<br>`src-tauri/src/commands/sync_cmd.rs` |
| 本地崩溃日志 | `src-tauri/src/logging/mod.rs` |
:::

```text
git grep -inE "firebase|crashlytics|sentry|appcenter|umeng|bugly|posthog|matomo|mixpanel|appsflyer|plausible|amplitude|telemetry|flurry|google-analytics" -- app/build.gradle.kts gradle/libs.versions.toml desktop/package.json desktop/pnpm-lock.yaml desktop/src-tauri/Cargo.toml desktop/src-tauri/Cargo.lock
```
