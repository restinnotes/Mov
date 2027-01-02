# Accounts & Sync

You can listen to music without registering a Mov. account. Read this page when you want cross-device sync, end-to-end encrypted backups, or local music management.

## Accounts & Sources {#accounts}

### Mov. Account vs. Music Platform Accounts

- **Music platform accounts** (Bilibili, NetEase Cloud Music, QQ Music, YouTube): Used only to access your existing collections, followed creators, and membership audio quality on those services. Credentials stay on your current device by default and connect directly to each platform.
- **Mov. account**: Used only to sync your custom playlists, listening history, and playback progress between phone and computer. Signing out of your Mov. account does not affect any music platforms signed in on your device.

### YouTube & Disabling Unused Sources

Searching public YouTube content and playing public playlists requires no sign-in. You only need to connect a YouTube account under **Advanced options** if you want to sync private playlists.

If you never use a particular platform, turn it off under **Enabled sources** (keep at least one active) to keep the interface clean and exclude it from unified search.

## Cloud Sync, Encryption & Switching Devices {#sync}

### Auto Sync & Cross-Device Handoff {#handoff}

::: only android
Sign in to the same Mov. account on your phone and computer, and enable **Auto Sync** and **Cross-device handoff**. When switching to another device, tap **Continue here** on Home to resume smoothly from 3 seconds earlier.
:::

::: only windows
Sign in to the same Mov. account on both devices and enable **Auto Sync** and **Cross-device handoff**:

![Windows · Continue here on Home](../website/help/handoff.webp)
:::

::: web
Sign in to the same Mov. account on both devices and enable **Auto Sync** and **Cross-device handoff**:

![Windows · Continue here on Home](../website/help/handoff.webp)
:::

### End-to-End Encryption & Backup Recovery Code {#e2ee}

Newly registered Mov. accounts **enable password-derived end-to-end encryption by default** (dual one-way derivation with `Argon2id` + `HKDF-SHA256`; your raw password never leaves your device, and the server only stores an auth-key hash alongside a wrapped random 32-byte data key):

- **No 64-character code needed for everyday sign-ins**: Simply sign in on a new device with your Mov. username and password; the client derives the key locally and decrypts your playlists, history, handoff state, and synced platform sessions automatically.
- **Keep your password safe**: There is currently no email password reset. If you forget your password, you cannot sign in or decrypt your cloud data.
- **64-character backup recovery code**: You can view and back up your emergency recovery code anytime in encryption settings.
- **Upgrading older accounts**: Legacy accounts without encryption cannot sync Bilibili or other platform sessions; legacy accounts using a 64-character recovery code can upgrade in place to password-derived end-to-end encryption by entering their current password in settings.

::: only android
Path: **Settings → Mov. Account & Sync → Advanced & Security → Encryption and recovery**.
:::

::: only windows
Path: **Settings → Account & Sync → Advanced & Security → End-to-End Encryption**.
:::

::: web
- **Android**: **Settings → Mov. Account & Sync → Advanced & Security → Encryption and recovery**
- **Windows**: **Settings → Account & Sync → Advanced & Security → End-to-End Encryption**
:::

### Encrypted Platform Sign-In Sync {#binding}

Music platform sessions (Bilibili, NetEase Cloud Music, QQ Music, YouTube) **are never uploaded unencrypted**; they sync only on accounts with End-to-End Encryption enabled (YouTube is unchecked by default).

::: only android
New accounts have End-to-End Encryption enabled out of the box—just check the platforms you want to carry over. When switching devices, signing in with your Mov. account and password restores your sessions automatically without re-scanning QR codes. Old devices can be revoked anytime under **Signed-in devices**.
:::

::: only windows
New accounts have End-to-End Encryption enabled by default (YouTube is unchecked by default). Signing in on a new device with your Mov. account and password restores your sessions automatically, and old devices can be revoked anytime under **Signed-in devices**.

![Windows · Encrypted platform sign-in sync](../website/help/binding.webp)
:::

::: web
New accounts have End-to-End Encryption enabled by default (YouTube is unchecked by default). Signing in on a new device with your Mov. account and password restores your sessions automatically, and old devices can be revoked anytime under **Signed-in devices**.

![Windows · Encrypted platform sign-in sync](../website/help/binding.webp)
:::

### Self-Hosted Sync (WebDAV / GitHub)

If the official sync server frequently times out on your network, or you prefer storing sync data on your own infrastructure:

::: only android
In **Settings → Mov. Account & Sync**, you can switch to:

- **WebDAV (Jianguoyun, Nextcloud, etc.)**: For Jianguoyun, enter an **app password** generated on the web portal rather than your account login password.
- **GitHub repository**: Make sure the repository is set to **Private** so your personal listening history is never exposed publicly.
:::

::: only windows
Under **Settings → Account & Sync**, expand **Alternative sync & local backup** to switch to:

- **WebDAV (Jianguoyun / Alist / Nextcloud, etc.)**: Common presets are built in; for Jianguoyun, use an **app password** generated on the web portal rather than your login password.
- **GitHub repository**: Always use a **Private** repository so your listening history stays private.
:::

::: web
In sync settings (on Windows, under **Alternative sync & local backup**), you can switch to:

- **WebDAV (Jianguoyun, Nextcloud, etc.)**: For Jianguoyun, use an **app password** generated on the web portal rather than your account login password.
- **GitHub repository**: Always set the repository to **Private** so your listening history stays private.
:::

## Local Audio, Backups & Audio Output {#offline}

### Local Audio & Offline Downloads

::: only android
Import local audio files from your phone under **Library → Offline**, filter downloaded and imported tracks by source, and delete items individually or in batches. Deleting a **Downloaded** track removes the cached audio copy; removing an item from **Local files** only clears it from the list and **never deletes the original file on your phone**.
:::

::: only windows
Add local music folders under **Library → Local**. You can customize the offline download folder and file naming template under **Settings → Storage & Network**.
:::

::: web
- **Android**: Import local audio under **Library → Offline**, and filter or remove downloads by source (removing an imported local track never deletes the original file on your phone).
- **Windows**: Add local folders under **Library → Local**; configure the download folder and file naming template under **Settings → Storage & Network**.
:::

Cloud sync **never uploads audio files themselves** (only playlists and listening records). Copy local lossless files to another device manually.

### Backing Up Playlists & Full Configuration

- **Export Playlists (JSON)**: Saves playlist track lists only—ideal for long-term archiving, with no account data included.
- **Export Full Config**: Includes music platform sessions, sync credentials, and keys. Use only for your own device migration, and **never share this file with anyone**.

### Audio Output & Community Stats

::: only android
- **USB Exclusive Playback**: When using an external dongle or USB DAC, enable exclusive mode in **Settings → Playback & Quality** to bypass Android system resampling. Supports bit-perfect mode, adaptive hardware volume steps, and safe fallback to system USB audio when non-bit-perfect exclusive mode is temporarily unavailable.
- **Open Stats**: View, disable, or withdraw your anonymous listening contributions anytime under **Settings → About → Open Stats**. See [Privacy & Network](MOV_DISCLOSURE_EN.md) for the exact payload.
:::

::: only windows
- **Output Device Hot-Switching**: Plugging in headphones or changing the Windows default audio device switches output seamlessly without restarting the player.
- **Community Listening Stats**: View, disable, or withdraw your anonymous listening contributions anytime under **Settings → About → Community Listening Stats**. See [Privacy & Network](MOV_DISCLOSURE_EN.md) for the exact payload.
:::

::: web
- **Android**: Enable **USB Exclusive Playback** in **Settings → Playback & Quality** for external USB DACs (supports bit-perfect mode and safe fallback to system USB playback when non-bit-perfect exclusive mode is unavailable); toggle or withdraw anonymous stats under **Settings → About → Open Stats**.
- **Windows**: Switching the default Windows audio device hot-switches playback automatically; toggle or withdraw anonymous stats under **Settings → About → Community Listening Stats**.

For full details on anonymous stats payloads and privacy boundaries, see [Privacy & Network](MOV_DISCLOSURE_EN.md).
:::
