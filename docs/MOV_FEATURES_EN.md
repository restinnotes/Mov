# All Features

::: only android
Complete feature and menu-path reference for Mov. on Android, organized by module for quick lookup.
:::

::: only windows
Complete feature and menu-path reference for Mov. on Windows, organized by module for quick lookup.
:::

::: web
Complete feature and settings reference organized by module—made for quick lookup and search rather than cover-to-cover reading. For illustrated walkthroughs, see the [User Guide](MOV_GUIDE_EN.md).
:::

## Sources & Search {#sources}

### Platform Integration & Unified Search

| Feature | Description | Where to find it |
| --- | --- | --- |
| Five sources in one | Combines local audio, Bilibili, NetEase Cloud Music, QQ Music, and YouTube; public tracks and local files play without a Mov. account | Home / Explore / Library |
| Enabled sources | Turn off unused platforms (keep at least one) to declutter navigation and skip them in search | Settings → Sources / Accounts |
| Bilingual alias search | Searching a composer, work, or performer in Chinese or English automatically includes cross-language aliases; sort by relevance or group by platform | Explore search bar |
| Collapsed restricted results | Tracks requiring a membership or unavailable in your region are collapsed at the bottom of search results | Bottom of search results |
| Automatic failure skip | If a platform fails several times in a row, unified search temporarily skips it; tap Retry or search that platform directly | Top banner in search results |
::: windows
| Per-search source filter | Toggle which platforms participate in a given unified search | Unified sources next to search bar |
:::

### Direct Links, Imports & Discovery

| Feature | Description | Where to find it |
| --- | --- | --- |
::: android
| Direct link paste (Android) | Paste a Bilibili, NetEase, or YouTube URL straight into Explore to open it | Explore search bar |
| YouTube channel browser (Android) | Tap a creator's name to browse their full upload history | Creator name in Now Playing |
:::
::: only android
| External playlist import | Import public YouTube playlists, NetEase playlists, or Bilibili collections by pasting a link | Link icon in Library |
:::
::: only windows
| External playlist import | Import public YouTube, NetEase, QQ Music playlists, or Bilibili collections by pasting a link | Link icon in Library |
:::
::: web
| External playlist import | Paste a public YouTube, NetEase, or Bilibili collection link to import (Windows also supports QQ Music playlists) | Link icon in Library |
:::
| Multi-creator feed filter | Select multiple followed Bilibili creators at once in Home updates | Home → Updates |
| Bilibili music feed filter | Recommended feed draws from your Bilibili home feed and filters for music and classical uploads | Home → For You |

## Playback & Queue {#playback}

### Queue Rules & Multi-Part Grouping

| Feature | Description | Where to find it |
| --- | --- | --- |
| Temporary search insert | Playing a track from search inserts it temporarily and returns to your original queue once finished | Tap/play from search results |
| Play Next ordering | Adding one track at a time puts the newest pick first; multi-selecting preserves original order | Track menu / multi-select bar |
| Undo switch / restore queue | Undo an accidental playlist switch immediately, or restore the most recent previous queue | Toast banner / Queue menu |
| Queue search & locate | Filter a long queue by keyword and jump straight to the currently playing track | Queue search / locate button |
| Auto-queue remaining parts | Opening any part of a multi-part upload queues the rest of that upload in order | Play any multi-part item |
| Multi-part group controls | Consecutive parts from the same upload collapse into a group; drag a whole group to reorder, merge split parts, move group to end, or remove group | Queue group menu / drag handle |
| Parts picker multi-select | Open a concert's parts list to pick specific movements to play, save to a playlist, or download | Android long-press cover / Windows parts badge |

### Controls, Chapters & Shared Listening

| Feature | Description | Where to find it |
| --- | --- | --- |
| Chapter markers & timestamps | Uploads with chapters show movement ticks on the progress bar; blue timestamps in descriptions and comments jump directly | Progress bar / info & comments |
| Sleep timer | Minute countdown plus End of current track or End of queue so movements are never cut off | Timer icon in Now Playing |
| Listen Together | Create or join a 6-character room to sync playback, position, queue, and loop/shuffle modes in real time | Now Playing menu / Settings |
::: android
| Now Playing gestures (Android) | Swipe left for Queue, swipe right for comments, long-press Heart to pick playlists, long-press cover for multi-part uploads | Now Playing screen |
| Lock screen & widgets (Android) | System media notification, Bluetooth controls, and home-screen widgets | Android widgets / notification |
:::
::: windows
| Global shortcuts (Windows) | `Space`, `↑`/`↓`, `Ctrl+←/→`, `Alt+←/→`, `Ctrl+F`, `Ctrl+K`, `Esc`; automatically stand down in inputs and modals | See [User Guide · Shortcuts](MOV_GUIDE_EN.md#reference) |
| Single / double-click play (Windows) | Track lists default to double-click play and can be switched to single-click | Settings → Playback |
| Persistent side panel (Windows) | Switch between Queue, description, and comments beside any page without leaving your list | Right side panel |
:::

## Audio & Output {#audio}

### Loudness, Boost & Equalizer

| Feature | Description | Where to find it |
| --- | --- | --- |
| Soft opening preservation | Crossfade and fade-in are off by default in classical mode so quiet openings are never clipped | Default (adjustable in Settings) |
| Auto volume normalization | Aligns each track to `-18 LUFS` with a `-1 dBTP` true-peak ceiling and **no dynamic range compression**, using Bilibili/YouTube loudness metadata or local peak scan | Android Sound sheet / Windows volume boost popover or Settings → Playback |
::: only android
| Per-track boost & safe limit | Boost quiet recordings individually with a lossless headroom limit indicator and clipping warning | Now Playing → Sound |
| 5-band equalizer & presets | Original, Soft Treble, and Less Bass presets plus expandable 5-band manual sliders | Now Playing → Sound |
| Playback speed | Adjust playback speed with quick presets | Now Playing → Sound |
:::
::: only windows
| Per-track boost & safe limit | Once global volume reaches 100%, a `+` button appears beside the slider to boost the active track (with lossless headroom limit) and toggle auto normalization | `+` beside volume slider in footer / Now Playing |
:::
::: web
| Per-track boost & safe limit | Boost quiet recordings individually with a lossless headroom indicator: in Sound sheet on Android, or via the `+` button beside the volume slider at 100% on Windows | Android Sound sheet / Windows `+` beside volume |
| 5-band EQ & speed (Android) | Original, Soft Treble, Less Bass presets plus manual 5-band sliders and playback speed | Android Now Playing → Sound |
:::

### Output Hardware

| Feature | Description | Where to find it |
| --- | --- | --- |
::: android
| USB DAC exclusive output (Android) | Bypasses Android system resampling for USB dongles/DACs; supports bit-perfect mode, adaptive hardware volume steps, and safe fallback to system USB playback when non-bit-perfect exclusive mode is unavailable | Settings → Playback & Quality |
:::
::: windows
| Output hot-switching (Windows) | Plugging in headphones or changing the Windows default audio device takes over automatically without restarting | Automatic |
:::

## Appearance & Customization {#appearance}

### Now Playing Backdrop & Theme

| Feature | Description | Where to find it |
| --- | --- | --- |
| 4 backdrop tiers | Solid accent (default, low power), Cover blur (low power, Android 12+), Soft flow (24 fps balanced), Full flow (60 fps); pauses rendering when paused, hidden, or screen off | Settings → Appearance → Now Playing backdrop |
| Dynamic cover color | Adapts the interface accent to the current album cover, or stays locked to a chosen fixed color | Settings → Appearance |
| Theme mode & custom wallpaper | System / Light / Dark mode plus optional custom background image with blur and darken controls | Settings → Appearance |
::: android
| Customize player buttons (Android) | Pick 0–7 quick buttons on Now Playing from 10 actions (presets: Minimal 0, Heart only 1, Classic 3); unselected actions move neatly into the More menu | Now Playing top-right More → Customize player buttons |
:::
::: windows
| Cover style & aspect ratio (Windows) | Switch between Disc/Card cover styles and Square (1:1) vs. Follow platform aspect ratio (e.g. Bilibili 4:3 / 16:10) | Settings → Appearance |
:::

### Language & Translation

| Feature | Description | Where to find it |
| --- | --- | --- |
::: only android
| App & classical work language | Switch app and classical work title language (restart to apply); in English mode, Bilibili titles and comments support automatic English translation while keeping originals accessible | Settings → General → Language |
:::
::: only windows
| App & classical work language | UI supports Simplified/Traditional Chinese, English, and Japanese; classical work title language can be set independently, with automatic English translation for Bilibili titles and comments in English mode | Settings → Appearance |
:::
::: web
| App & classical work language | Set in Settings → General → Language on Android, or Settings → Appearance on Windows (with independent work-title language); English mode supports automatic English translation of Bilibili titles and comments on both | Settings → General / Appearance |
:::

## Classical Recognition, Library & Stats {#library}

### Offline Recognition & Playlists

| Feature | Description | Where to find it |
| --- | --- | --- |
| Offline classical recognition | Identifies composer, work, and performers offline in the background to power Smart Lists, listening stats, and bilingual search | Automatic |
| Original titles & track details | Lists and Now Playing always show raw titles verbatim without rewriting; inspect and copy full truncated titles or parent Bilibili upload titles anytime | Android track menu / Windows right-click title |
| Cross-platform mixed playlists | Mix local audio and all four streaming platforms inside a single playlist | Library → Playlists |
| Batch edit & drag reorder | Multi-select to move, save, download, or remove tracks, and drag to reorder | Android long-press / Windows multi-select & drag |
::: android
| Classical playlist sorting (Android) | Sort tracks in a playlist by composer, work, and classical metadata | Playlist top-right menu |
:::
::: windows
| Drag to playlist (Windows) | Drag tracks from any list straight onto a playlist in the left sidebar | Track list → Left sidebar |
:::

### Smart Lists, Listening Stats & AI Organize

| Feature | Description | Where to find it |
| --- | --- | --- |
| Smart Lists | Groups recordings you have played by composer, work, and performer so you can find versions without remembering titles; completes multi-part concerts automatically | Home / Smart Lists |
| Actual listening time stats | Counts only time actually listened, crediting every performer on joint recordings; local recording can be disabled anytime | Playback Stats |
| AI Organize | Copy or export your catalog for review in any AI tool, then paste or import changes with diff preview, manual opt-in for out-of-catalog names, and one-step undo—never changes raw titles or playlist order, and never uploads automatically | Smart Lists / Stats → AI Organize |
| Listening history | Browse, filter, and delete recently played tracks with tombstone-aware sync across devices | Home / Recent |

## Accounts, Sync & Local Files {#sync-local}

### Cloud Sync & Privacy

| Feature | Description | Where to find it |
| --- | --- | --- |
| Password-derived E2EE | New Mov. accounts enable local key derivation (`Argon2id` + `HKDF-SHA256`) by default; sign in on a new device with username and password, plus a 64-character emergency recovery code | See [Accounts & Sync · E2EE](MOV_ADVANCED_EN.md#e2ee) |
| Encrypted platform session sync | Opt in to sync Bilibili, NetEase, QQ Music, and YouTube (off by default) sign-ins encrypted end to end, and revoke old devices anytime | See [Accounts & Sync · Session Sync](MOV_ADVANCED_EN.md#binding) |
| Cross-device handoff | Sign in to the same Mov. account on phone and PC, then click Continue here on Home to resume 3 seconds earlier | Home handoff card |
| Self-hosted sync (WebDAV / GitHub) | Three-way merged sync via Jianguoyun/Alist WebDAV or a private GitHub repository, cross-compatible between Android and Windows | Sync settings |
| Anonymous community stats | Opt-out anytime, preview the exact JSON payload, or withdraw all uploaded records in one tap; excludes local files and account names | Android Open Stats / Windows Community Listening Stats |

### Local Audio, Downloads & Backups

| Feature | Description | Where to find it |
| --- | --- | --- |
::: only android
| Local audio & offline downloads | Import audio from your phone and filter downloaded vs. local tracks by source; removing an imported local file never deletes the file on disk; preview downloads are blocked automatically | Library → Offline |
:::
::: only windows
| Local audio & offline downloads | Scan local music folders, customize download directory and filename templates, reveal files in Explorer, and automatically block preview-only downloads | Library → Local / Downloads / Settings → Storage & Network |
:::
::: web
| Local audio & offline downloads | Import and filter by source under Library → Offline on Android; scan folders and customize download path/naming under Settings → Storage & Network on Windows; preview downloads are blocked on both | Library / Downloads |
:::
| Playlist & full config backups | Export Playlists (JSON) saves track lists only for archiving; Export Full Config includes sessions and sync keys for personal migration only | Sync & backup settings |
| Onboarding replay & local logs | Replay first-run setup and one-shot hints anytime; crash logs stay on device unless exported manually | Settings → About |

::: web
## Android vs. Windows Comparison {#platform-diff}

| Area | Android | Windows |
| --- | --- | --- |
| Search & Import | Direct link paste in Explore, tap creator for YouTube channel | Per-search platform toggle, QQ Music playlist import |
| Playback & Library | Now Playing gestures, 0–7 customizable player buttons, classical playlist sorting, home widgets | Persistent side panel, global shortcuts, single/double-click toggle, drag to sidebar playlists |
| Audio & Appearance | USB DAC exclusive output (with bit-perfect), 5-band EQ & classical presets, playback speed | Automatic output device hot-switching, `+` per-track boost popover at 100% volume, cover aspect toggle |
| Offline & Downloads | App-private storage managed by source under Library → Offline | Custom download directory and naming template, reveal in Explorer |
| Stats Setting | Settings → About → Open Stats | Settings → About → Community Listening Stats |
:::
