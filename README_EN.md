# Mov.

**Mov. is a one-stop streaming player for classical music listeners on Android.** Search for a recording across services, listen to a collection in its original order, and find the part you last played.

[Download](https://github.com/restinnotes/Mov/releases) · [Installation (中文)](docs/guide/install.md) · [Documentation (中文)](docs/README.md) · [中文首页](README.md)

> **Which version is this?** This page describes the `classical-clean` development branch. As of December 19, 2026, the latest public APK is the [September 22 NeriClassical release](https://github.com/restinnotes/Mov/releases/tag/NeriClassical-c6075fa7.09221307). It does not include all the screens or features below.

<img src="docs/screenshots/01-player-portrait.png" alt="The portrait player shows the recording title, progress and playback controls below the cover." width="340">

### Find the performance you have in mind

In Explore, search by work, catalogue number or performer. Bilibili is the default. Choose aggregate search to include Bilibili, NetEase Cloud Music and YouTube if enabled. Results stay grouped by service: identical titles need not be the same performance.

### Start with Schumann without rearranging the collection

Suppose a Cortot collection puts Chopin before Schumann. Tap the Schumann result and that is what plays first. If Bilibili supplies the collection order, Chopin still comes before it in the queue. Bilibili video parts are separate queue items. In the portrait player, swipe right to the source page. If the current part has published chapters, tap a chapter to play from its start.

<img src="docs/screenshots/03-collection-queue.png" alt="The selected recording stays in its original position in the Bilibili collection queue." width="340">

### Come back to a recording

Tap the heart to save the current track, or hold it to choose a playlist. Your home screen distinguishes videos you browsed from recordings you played. For a multi-part Bilibili video, the recent-plays list takes you back to the part you last heard. The Offline shelf lists readable imports and confirmed downloads, not temporary streaming cache.

Mov. does not host a catalogue. Finding an item does not guarantee full playback or a download; the service, account, region and rights for that item still apply. [Sources and offline files (Chinese)](docs/guide/library-and-sources.md)

### Before you install

Download the APK from the release’s Assets section, not the source ZIP. The current development branch requires Android 9 or later. An in-place update needs the same package ID, a compatible signing certificate, and an equal or higher version code. If Android rejects the update, keep your existing app and check the two builds rather than uninstalling first.

Public NetEase song search does not require sign-in. An account may still be needed to view your platform library or play a particular recording. Optional GitHub/WebDAV sync in Settings copies supported playlist and listening records, not imported audio or downloaded copies.

### About

Mov. is short for *movement*. It began as a fork of [NeriPlayer](https://github.com/cwuom/NeriPlayer) and is maintained independently. It retains the original copyright notices and the [GNU GPL v3](LICENSE). See [credits and file-specific licences](docs/provenance.md) and [the contributor guide](CONTRIBUTING_EN.md).
