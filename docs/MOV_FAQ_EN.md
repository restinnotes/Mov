# FAQ

Common questions about accounts, search, offline files, and cross-device sync.

## Accounts & Search {#faq-account}

### Can I listen without a Mov. account?

Yes. Local audio and public tracks across platforms work immediately without an account. You only need a Mov. account if you want to sync playlists and hand off playback between your phone and PC.

### Why aren't results from a platform showing up?

::: only android
First check **Enabled sources** to make sure that platform isn't turned off. If a platform fails several requests in a row, unified search temporarily skips it—tap **Retry** or switch directly to that platform's tab to search it individually.
:::

::: only windows
First check **Enabled sources** to make sure the platform is enabled, and check the **Unified sources** toggle next to the search bar. If a platform fails several requests in a row, unified search temporarily skips it—click **Retry** or search on that platform directly.
:::

::: web
First check **Enabled sources** to make sure the platform isn't disabled (on Windows, also check the **Unified sources** toggle next to the search bar). If a platform fails several requests in a row, unified search temporarily skips it—tap **Retry** or search that platform directly.
:::

### Why are some search results collapsed at the bottom?

Those tracks likely require a platform membership or are unavailable in your region. Mov. collapses them at the bottom by default to keep results uncluttered. Expand the section anytime to browse them; actual playability depends on platform permissions.

### Why can I only hear a preview, or why is download blocked?

When your account lacks full playback rights on that platform, the service only returns a short preview clip. Mov. blocks preview downloads automatically so you don't end up saving truncated 30-second files.

### How does Mov. handle Chinese titles and comments on Bilibili?

When Mov. is set to English, recognized classical works display standardized English titles, and Bilibili video titles and comments can be automatically translated into English. You can always inspect the original Chinese title (right-click a track on Windows or open the Source Inspector / track details).

## Playback & Files {#faq-playback}

::: android
### Why does playback stop shortly after the screen turns off?

Your phone's battery optimization is terminating background playback. Open system settings, find **Mov.**, allow background activity, and set battery optimization to **Unrestricted**.
:::

::: only android
### Why can't my file manager or system music app find downloaded tracks?
:::

::: only windows
### Where are downloaded audio files saved?
:::

::: web
### Where are downloaded audio files saved?
:::

::: only android
Due to Android storage restrictions, offline downloads are stored in Mov.'s app-private directory, so other music apps won't scan them. Play, filter by source, and delete them directly under **Library → Offline**.
:::

::: only windows
Open **Downloads** in the left sidebar and click to reveal the local folder in File Explorer. You can also change the download directory under **Settings → Storage & Network**.
:::

::: web
- **Android**: Due to Android storage restrictions, offline downloads are stored in Mov.'s app-private directory and won't appear in system music apps. Manage and play them directly under **Library → Offline**.
- **Windows**: Open **Downloads** in the left sidebar to open the folder directly, or change the download location under **Settings → Storage & Network**.
:::

### What if a work, composer, or performer is misidentified?

Open **Smart Lists** or **Playback Stats**, click **AI Organize**, send the exported list to your preferred AI to review, and paste or import the corrected result back. See [Actual Listening Time & AI Organize](MOV_GUIDE_EN.md#review) for the full workflow.

### What if some classical recordings are much quieter than others?

Turn on **Auto volume normalization**. Mov. applies a flat per-track gain aligned to `-18 LUFS` with a `-1 dBTP` peak ceiling and **no dynamic compression**, preserving full symphonic range.

::: only android
If a historical recording is still too quiet, open **Sound** in Now Playing and raise **Current track boost**—it shows a lossless headroom limit from loudness metadata or local peak scans so you can avoid clipping.
:::

::: only windows
If a historical recording is still too quiet, raise the volume slider to 100% to reveal the **`+` boost button** on the right. Click it to boost the active track (with a lossless headroom limit) or toggle Auto volume normalization.
:::

::: web
If a specific recording is still too quiet, raise **Current track boost** (with a lossless headroom limit): inside Now Playing → **Sound** on Android, or via the **`+`** button that appears beside the volume slider at 100% on Windows.
:::

### Does the animated Now Playing backdrop drain battery?

The default **Solid accent** mode uses zero continuous GPU work. Under **Settings → Appearance**, you can switch to **Cover blur** (static, low power), **Soft flow** (capped at 24 fps), or **Full flow** (60 fps). Animation stops automatically whenever playback is paused, the app is hidden, or the screen turns off.

::: android
### How do I change which buttons appear on the Android Now Playing screen?

Open top-right **More** in Now Playing and tap **Customize player buttons** at the bottom. Pick 0–7 buttons from 10 actions (or pick Minimal 0, Heart only 1, or Classic 3 presets); unselected actions stay neatly inside the **More** menu.
:::

## Sync & Network {#faq-sync}

### Why didn't playlists sync between my phone and PC?

Check these three items in order:

1. Both devices are signed in to the same Mov. account with **Auto Sync** enabled.
2. If you use a legacy account encrypted with a 64-character recovery code, make sure the new device has unlocked with that code (newer accounts unlock automatically with your account password).
3. Your network can reach the sync server (the official sync node is hosted overseas; try a proxy if direct connections time out).

### Which platforms require a proxy? What if sync keeps timing out?

::: only android
Local files, Bilibili, NetEase Cloud Music, and QQ Music connect directly; YouTube requires a proxy where blocked (if your proxy region does not support YouTube Music, Mov. falls back to standard YouTube automatically—switch nodes and retry). If the official sync node keeps timing out, switch to [Self-Hosted Sync (WebDAV / GitHub private repo)](MOV_ADVANCED_EN.md#sync).
:::

::: only windows
Local files, Bilibili, NetEase Cloud Music, and QQ Music connect directly; YouTube requires a proxy where blocked. If the official sync node keeps timing out, switch to [Self-Hosted Sync (WebDAV / GitHub private repo)](MOV_ADVANCED_EN.md#sync).
:::

::: web
Local files, Bilibili, NetEase Cloud Music, and QQ Music connect directly; YouTube requires a proxy where blocked (on Android, if a proxy region lacks YouTube Music, Mov. automatically falls back to standard YouTube—switch nodes and retry). If the official sync node keeps timing out, switch to [Self-Hosted Sync (WebDAV / GitHub private repo)](MOV_ADVANCED_EN.md#sync).
:::

### Why don't local files from my phone appear on my PC?

Cloud sync only transfers playlists and listening records—**it never uploads audio files themselves**. Copy your local lossless files to your computer manually and add that folder under **Library → Local**.

### Why didn't my Bilibili or NetEase sign-in sync to another device?

Music platform sessions (Bilibili, NetEase Cloud Music, QQ Music, YouTube) **only sync with End-to-End Encryption enabled** and are never uploaded in plaintext. Newly registered Mov. accounts enable password-based End-to-End Encryption automatically; if you use an older unencrypted account, enter your current password in sync settings to upgrade in place, then check **Sync platform sign-ins**.

### What if I forget my password or lose my 64-character recovery code?

Newer accounts derive the encryption key locally from your Mov. password, so switching devices only requires signing in with your username and password—**you don't need to type the 64-character code for routine logins**. You can still view and back up your emergency recovery code anytime in encryption settings. Because there is no email reset, please keep your password safe. For legacy recovery-code accounts, any device that is still unlocked can display the recovery code or upgrade it to password-derived encryption—see [End-to-End Encryption & Backup Recovery Code](MOV_ADVANCED_EN.md#e2ee).

## Other {#faq-guide}

### Are macOS, iOS, or HarmonyOS supported?

Android and Windows are officially maintained. An **experimental macOS preview** is available on GitHub Releases as a pre-release (the developer does not own a Mac, so it is **untested on real hardware**, ad-hoc signed, and not notarized—feedback and PRs are welcome). iOS and HarmonyOS NEXT are not officially maintained, though the source code is open on GitHub.

### How do I replay the onboarding tour and page hints?

Open **Settings → About → Onboarding guide** to launch it again anytime.
