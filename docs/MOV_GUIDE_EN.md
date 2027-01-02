# User Guide

::: only android
Visual guide to Now Playing gestures, multi-part selection, mixed playlists, and AI Organize. For the full feature and settings reference, see [All Features](MOV_FEATURES_EN.md).
:::

::: only windows
Visual guide to the side panel, multi-part selection, mixed playlists, AI Organize, and keyboard shortcuts. For the full feature and settings reference, see [All Features](MOV_FEATURES_EN.md).
:::

::: web
Visual guide to playback gestures, multi-part selection, mixed playlists, AI Organize, and keyboard shortcuts. For the complete feature reference and platform comparison, see [All Features](MOV_FEATURES_EN.md).
:::

## Playback & Multi-Part Uploads {#playback}

### Play Next & Queue Rules

- Playing a track from search **inserts it temporarily** and resumes your previous queue once it finishes.
- Choosing **Play Next** one track at a time places the newest pick at the front; selecting multiple tracks preserves their original order.
- Switched playlists by mistake? Tap **Undo** right away, or choose **Restore previous queue** inside the Queue (keeps the most recent one).

### Now Playing & Queue

::: only android
- **Long-press a track** in the Queue to multi-select or drag to reorder (also available from the top-right menu). Multi-part groups from the same upload can be dragged as a group, merged back together if split, or moved to the end.
- Open the top-right **More** menu in Now Playing to view full-resolution cover art, or tap **Customize player buttons** at the bottom to pick 0–7 quick buttons on the player face (the rest stay neatly in the menu).

![Android · Now Playing gestures](../website/help/player.webp)
:::

::: only windows
- **Right-click** any track title to inspect and copy the full title (plus the parent upload title for multi-part Bilibili tracks).
- Multi-part groups in the Queue can be dragged as a group, merged back together if split, moved to the end, or removed together.

![Windows · Queue and side panel](../website/help/queue.webp)
:::

::: web
- **Android**: Long-press a track in the Queue to multi-select or drag to reorder; open top-right **More** in Now Playing for full-resolution cover art or **Customize player buttons** (0–7 buttons on the player face).
- **Windows**: **Right-click** a track title to inspect and copy the full title (plus the parent upload title on multi-part Bilibili tracks).
- **Queue on both**: Multi-part groups from the same upload can be dragged as a group, merged back together if split, moved to the end, or removed together.

![Android · Now Playing gestures](../website/help/player.webp)

![Windows · Queue and side panel](../website/help/queue.webp)
:::

### Original Titles, Movements & Bilibili Translation

::: only android
Uploads with chapters display movement markers directly on the progress bar. When Mov. is set to English, Bilibili video titles and comments can be automatically translated into English while keeping the original title one tap away.

![Android · Chapters and timestamps](../website/help/chapters.webp)
:::

::: only windows
Uploads with chapters display movement markers on the progress bar, and blue timestamps in descriptions and comments jump straight to that moment. When Mov. is set to English, Bilibili titles and comments in the Source Inspector can be automatically translated into English (right-click any title anytime to view the original).
:::

::: web
Uploads with chapters display movement markers on the progress bar, and blue timestamps in descriptions and comments jump straight to that moment. When Mov. is set to English, Bilibili titles and comments can be automatically translated into English while letting you inspect the original text anytime.

![Android · Chapters and timestamps](../website/help/chapters.webp)
:::

### Multi-Part Uploads & Selecting Movements {#multip}

Opening any part of a multi-part upload automatically queues the remaining parts of that upload in order—without pulling in an entire compilation or album.

::: only android
![Android · Open parts picker and multi-select](../website/help/parts.webp)
![Android · Save selected parts to a playlist](../website/help/selected.webp)
:::

::: only windows
Click the multi-part badge to open the parts picker:

![Windows · Multi-select video parts](../website/help/selection.webp)
:::

::: web
On Android, **long-press the cover art** in Now Playing to open the parts picker; on Windows, click the multi-part badge:

![Android · Open parts picker and multi-select](../website/help/parts.webp)
![Android · Save selected parts to a playlist](../website/help/selected.webp)

![Windows · Multi-select video parts](../website/help/selection.webp)
:::

### Sleep Timer {#timer}

::: only android
![Android · Stop after current track](../website/help/timer.webp)
:::

::: only windows
In addition to a minute countdown, you can choose **End of current track** or **End of Queue** so a movement is never cut off mid-phrase.
:::

::: web
![Android · Stop after current track](../website/help/timer.webp)
:::

### Auto Normalization & Per-Track Boost {#loudness}

**Auto volume normalization** aligns each track to `-18 LUFS` with a `-1 dBTP` peak ceiling and **no dynamic compression**, keeping symphonic peaks intact.

::: only android
For unusually quiet historical recordings, open **Sound** in Now Playing to toggle Auto volume normalization or raise **Current track boost**. Mov. shows a lossless headroom limit based on Bilibili/YouTube loudness metadata or local peak scans, and warns if you push past it.
:::

::: only windows
When global volume reaches 100%, a **`+` boost button** appears to the right of the volume slider. Click it to boost the active track (with a lossless headroom limit indicator) and toggle Auto volume normalization.
:::

::: web
For unusually quiet recordings, turn on Auto volume normalization or boost the active track individually (with a lossless headroom indicator from platform loudness metadata or local peak scans):

- **Android**: Adjust inside Now Playing → **Sound**.
- **Windows**: Raise global volume to 100% and click the **`+`** button that appears beside the slider.
:::

### Now Playing Backdrop & Cover Ratio {#visuals}

Choose from four Now Playing backdrops under **Settings → Appearance**: **Solid accent** (default, low power), **Cover blur** (low power, Android 12+), **Soft flow** (24 fps balanced), and **Full flow** (60 fps). Animated rendering pauses automatically when playback pauses, the window is hidden, or the screen turns off.

::: only windows
On Windows, **Settings → Appearance** also lets you switch cover ratio between **Square (1:1)** and **Follow platform** (preserving native aspect ratios such as Bilibili 4:3 / 16:10).
:::

::: web
Windows also supports switching cover ratio between Square (1:1) and Follow platform under **Settings → Appearance**.
:::

## Finding Music & Playlists {#library}

### Cross-Platform Mixed Playlists

::: only android
Combine local audio and all four streaming platforms inside a single playlist.

![Android · Batch playlist management and sorting](../website/help/playlistandroid.webp)
:::

::: only windows
![Windows · Cross-platform mixed playlist](../website/help/playlist.webp)
:::

::: web
![Android · Batch playlist management and sorting](../website/help/playlistandroid.webp)

![Windows · Cross-platform mixed playlist](../website/help/playlist.webp)
:::

### Unified Search & Collapsed Results

Tracks that require a membership or are currently unavailable are collapsed at the bottom of search results by default; expand them anytime to inspect.

::: windows
![Windows · Unified cross-platform search](../website/help/search.webp)
:::

::: only android
### Paste Links, Import Playlists & Channels

- **Import playlists**: Tap the link icon in **Library** and paste a public YouTube, NetEase Cloud Music, or Bilibili collection link.
- **Browse YouTube channels**: Tap the creator's name in Now Playing to explore their full upload history.

![Android · Paste a link directly in Explore](../website/help/explorelink.webp)
:::

::: only windows
### Import External Playlists

Click the link icon in **Library** and paste a public YouTube, NetEase Cloud Music, QQ Music, or Bilibili collection link to import it.
:::

::: web
### Paste Links, Import Playlists & Channels

- **Import playlists**: Click the link icon in **Library** and paste a public YouTube, NetEase Cloud Music, or Bilibili collection link (Windows also supports QQ Music playlists).
- **Browse YouTube channels (Android)**: Tap the creator's name in Now Playing to browse their full upload history.

![Android · Paste a link directly in Explore](../website/help/explorelink.webp)
:::

### Filter Multiple Creators on Home

::: only android
![Android · Filter multiple followed creators on Home](../website/help/feedfilter.webp)
:::

::: only windows
In **Home → Updates**, you can filter by multiple followed creators at once.
:::

::: web
![Android · Filter multiple followed creators on Home](../website/help/feedfilter.webp)
:::

### Classical Work Language & Auto-Translation

::: only android
Change the display language in **Settings → General → Language** (restart to take full effect). In English mode, recognized classical works use English titles and Bilibili video titles and comments support automatic English translation.
:::

::: only windows
Configure work title language in **Settings → Appearance → Classical work title language**. When the interface is set to English, Bilibili titles and comments also support automatic English translation.
:::

::: web
- **Android**: **Settings → General → Language** (restart to take effect).
- **Windows**: **Settings → Appearance → Classical work title language**.

In English mode, recognized classical works display English titles and Bilibili video titles and comments support automatic English translation.
:::

## Smart Lists, Listening Stats & AI Organize {#smart}

### Smart Lists

::: only android
![Android · Smart Lists](../website/help/smartandroid.webp)
:::

::: only windows
![Windows · Smart Lists](../website/help/smart.webp)
:::

::: web
![Android · Smart Lists](../website/help/smartandroid.webp)

![Windows · Smart Lists](../website/help/smart.webp)
:::

### Actual Listening Time & AI Organize {#review}

In joint recordings, each performer is credited with the listening duration. **AI Organize** only refines your local classical classification—it never alters original titles or playlist order, and can be undone anytime. Mov. never uploads your library to any AI automatically (for large libraries, choose **Organize via file**).

::: only android
If you prefer not to record local listening stats, turn off **Record local listening stats** in **Settings → About**.

![Android · Actual listening time stats](../website/help/reviewentry.webp)
![Android · Export catalog for AI Organize](../website/help/reviewexport.webp)
:::

::: only windows
![Windows · Playback stats and AI Organize](../website/help/reviewpc.webp)
:::

::: web
On Android, you can disable local listening stats in **Settings → About → Record local listening stats**.

![Android · Actual listening time stats](../website/help/reviewentry.webp)
![Android · Export catalog for AI Organize](../website/help/reviewexport.webp)

![Windows · Playback stats and AI Organize](../website/help/reviewpc.webp)
:::

::: windows
## Keyboard Shortcuts {#reference}

### Windows Keyboard Shortcuts

Shortcuts automatically stand down whenever a text field, IME candidate window, or modal dialog is active.

| Shortcut | Action |
| --- | --- |
| `Space` | Play / pause |
| `↑` / `↓` | Expand / collapse Now Playing |
| `Ctrl` + `←` / `→` | Previous / next track |
| `Alt` + `←` / `→` | Navigate back / forward |
| `Ctrl` + `F` | Filter current page / search Queue |
| `Ctrl` + `K` | Global search |
| `Esc` | Exit input / close dialog or Now Playing |
:::

::: web
For the complete feature reference, settings locations, and platform comparison, see [All Features](MOV_FEATURES_EN.md#platform-diff).
:::
