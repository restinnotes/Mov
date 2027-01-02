# Privacy & Network

Mov. connects directly to each music platform with zero third-party analytics or crash-reporting SDKs. Cloud sync and anonymous statistics can each be turned off independently. See [Release & Source Code](https://mov-download.pages.dev/en/license.html) for installer checksums and source code.

## Frequently Asked Questions {#questions}

### Are my music platform sign-ins uploaded?

Standard cloud sync **never** uploads cookies or credentials for any music platform—they stay on your device.

If you enable End-to-End Encryption and **explicitly opt in** to platform session sync (YouTube is unchecked by default), credentials are encrypted locally with `AES-256-GCM` before being sent to `/v1/credentials/{provider}`. The server cannot decrypt them, and old devices can be revoked anytime under **Signed-in devices**.

> A manual **Export Full Config** file contains sign-in sessions and keys for personal device migration only—never share it with anyone.

### Can the developer see what I listen to?

That depends on which optional features you enable:

- **Everything off**: All playlists and listening records stay strictly on your device (streaming online tracks still contacts the respective music platform directly).
- **Standard (unencrypted) sync**: The sync server can technically read synced playlists, listening history, and handoff state, though never your platform cookies.
- **End-to-End Encrypted sync**: Everything is encrypted on-device with `AES-256-GCM` before upload, so the server cannot see what you listen to (new accounts derive auth and encryption keys locally via `Argon2id` + `HKDF-SHA256`, and raw passwords are never uploaded; the server still sees account username, key fingerprint, sync timestamps, and payload sizes).
::: only android
- **Open Stats**: Checked by default during first-run onboarding for new users (skipping onboarding or upgrading from older versions does not turn it on). Every 6 hours, it uploads date, platform, online track ID (Bilibili BV & part cid, YouTube videoId, NetEase song ID, QQ songmid), canonical work ID, actual listening duration, and play count using a standalone random token—for community recommendations and improving recognition. It never uploads your username, playlists, raw titles, or local files/paths, and data is aggregated only once at least 10 distinct devices contribute. You can disable it and withdraw all uploaded records in one tap under **Settings → About → Open Stats**.
:::
::: only windows
- **Community Listening Stats**: Checked by default during first-run onboarding for new users (skipping onboarding or upgrading from older versions does not turn it on). Every 6 hours, it uploads date, platform, online track ID (Bilibili BV & part cid, YouTube videoId, NetEase song ID, QQ songmid), canonical work ID, actual listening duration, and play count using a standalone random token—for community recommendations and improving recognition. It never uploads your username, playlists, raw titles, or local files/paths, and data is aggregated only once at least 10 distinct devices contribute. You can disable it and withdraw all uploaded records in one click under **Settings → About → Community Listening Stats**.
:::
::: web
- **Anonymous Listening Stats** (**Open Stats** on Android, **Community Listening Stats** on Windows): Checked by default during first-run onboarding for new users (skipping onboarding or upgrading from older versions does not turn it on). Every 6 hours, it uploads date, platform, online track ID (Bilibili BV & part cid, YouTube videoId, NetEase song ID, QQ songmid), canonical work ID, actual listening duration, and play count using a standalone random token—for community recommendations and improving recognition. It never uploads your username, playlists, raw titles, or local files/paths, and data is aggregated only once at least 10 distinct devices contribute. You can disable it and withdraw all uploaded records anytime under **Settings → About**.
:::

### What if development stops or the app crashes?

Your playlists and listening records are stored locally, and you can export JSON playlists anytime as a backup. Mov. contains no Firebase, Sentry, Umeng, Bugly, or similar telemetry/crash SDKs. Crash logs are written only to your local device and leave your machine only if you manually export and send them.

## Network Activity {#network}

| Action | Destination | Data Sent |
| --- | --- | --- |
| Local playback / stats / recognition | On-device | Offline (included in sync only if enabled) |
| Search / feeds / playback | Bilibili, NetEase, QQ Music, YouTube | Search queries, track IDs, and platform credentials |
| Membership check | QQ Music, NetEase | Used to collapse restricted search results |
| Sign in to Mov. account | `mov-cloud-sync.restinnotes.workers.dev` | Username, derived auth key (raw password not sent on new accounts), generic device type |
| Sync playlists & history | `mov-cloud-sync.restinnotes.workers.dev` | Playlists, history, stats, random device ID (no audio files or cookies) |
| Cross-device handoff | `.../v1/playback` | Online track ID, cover URL, position, speed, random device & session IDs |
| Encrypted session sync | `.../v1/credentials`, `/v1/devices` | Ciphertext credentials, key fingerprint, device list & ephemeral public key |
| WebDAV / GitHub sync | User-configured | Same playlist sync payload (keep GitHub repo private) |
| Check for updates | `mov-download.pages.dev/update.json` | Public release manifest (can be disabled) |
::: web
| Open Stats / Community Listening Stats | `.../v1/open-stats` | Date, platform, online track ID, canonical ID, duration/count, random token (no local files) |
:::
::: only android
| Open Stats | `.../v1/open-stats` | Date, platform, online track ID, canonical ID, duration/count, random token (no local files) |
:::
::: only windows
| Community Listening Stats | `.../v1/open-stats` | Date, platform, online track ID, canonical ID, duration/count, random token (no local files) |
:::

::: android
## Android Permissions {#permissions}

Mov. never requests camera, microphone, location, or contacts permissions:

| Permission | Purpose |
| --- | --- |
| Network / network state | Audio streaming, cloud sync, reconnect handling |
| Foreground media / notifications | Lock-screen playback and media controls |
| Wake lock / ignore battery optimization | Prevents long movements from being killed while screen is off |
| Bluetooth / modify audio settings | Headset controls and USB DAC output |
| Read audio / storage | Local audio files and offline downloads |
| Vibration | Haptic feedback (optional) |
| Boot completed broadcast | Lets WorkManager resume background sync silently |
:::

## Self-Verification {#verify}

::: windows
### Verify Installer Checksum

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Mov-Setup.exe | Format-List Path, Hash
Get-AuthenticodeSignature -LiteralPath .\Mov-Setup.exe | Select-Object Status
```

Because Mov. does not purchase a commercial code-signing certificate, the second command returns `NotSigned`.
:::

::: android
### Verify Signature & Permissions

```text
apksigner verify --print-certs Mov.apk
aapt dump permissions Mov.apk
```

Signing certificate SHA-256: `c3b3f522f1666f99e03d1c15eb8fbb1773e089fb4787005f9fce51bbce7d985c`
:::

### Key Source Files

::: web
| Audit Area | Android (`app/`) | Windows / Server (`desktop/`) |
| --- | --- | --- |
| Auth & toggles | `data/sync/webdav/MovCloudAuthClient.kt`<br>`ui/viewmodel/WebDavSyncViewModel.kt` | `src-tauri/src/commands/sync_cmd.rs`<br>`src/stores/sync.ts` |
| Sync schema | `data/sync/model/SyncDataModels.kt` | `src-tauri/src/sync/manager.rs` |
| Encrypted binding | `data/sync/webdav/MovAccountBinding.kt`<br>`data/sync/webdav/MovEnvelope.kt`<br>`data/sync/webdav/MovPasswordE2ee.kt` | `src-tauri/src/sync/account_binding.rs`<br>`src-tauri/src/sync/argon2id.rs`<br>`src/stores/accountBinding.ts`<br>`cloud-sync/src/credentials.ts` |
| Cross-device handoff | `data/sync/webdav/MovPlayback.kt` | `src/stores/handoff.ts`<br>`src-tauri/src/commands/sync_cmd.rs` |
| Local crash logs | `util/crash/CrashReportStore.kt`<br>`activity/MainActivity.kt` | `src-tauri/src/logging/mod.rs` |
:::

::: only android
| Audit Area | Path (`app/`) |
| --- | --- |
| Auth & toggles | `data/sync/webdav/MovCloudAuthClient.kt`<br>`ui/viewmodel/WebDavSyncViewModel.kt` |
| Sync schema | `data/sync/model/SyncDataModels.kt` |
| Encrypted binding | `data/sync/webdav/MovAccountBinding.kt`<br>`data/sync/webdav/MovEnvelope.kt`<br>`data/sync/webdav/MovPasswordE2ee.kt` |
| Cross-device handoff | `data/sync/webdav/MovPlayback.kt` |
| Local crash logs | `util/crash/CrashReportStore.kt`<br>`activity/MainActivity.kt` |
:::

::: only windows
| Audit Area | Path (`desktop/`) |
| --- | --- |
| Auth & toggles | `src-tauri/src/commands/sync_cmd.rs`<br>`src/stores/sync.ts` |
| Sync schema | `src-tauri/src/sync/manager.rs` |
| Encrypted binding | `src-tauri/src/sync/account_binding.rs`<br>`src-tauri/src/sync/argon2id.rs`<br>`src/stores/accountBinding.ts`<br>`cloud-sync/src/credentials.ts` |
| Cross-device handoff | `src/stores/handoff.ts`<br>`src-tauri/src/commands/sync_cmd.rs` |
| Local crash logs | `src-tauri/src/logging/mod.rs` |
:::

```text
git grep -inE "firebase|crashlytics|sentry|appcenter|umeng|bugly|posthog|matomo|mixpanel|appsflyer|plausible|amplitude|telemetry|flurry|google-analytics" -- app/build.gradle.kts gradle/libs.versions.toml desktop/package.json desktop/pnpm-lock.yaml desktop/src-tauri/Cargo.toml desktop/src-tauri/Cargo.lock
```
