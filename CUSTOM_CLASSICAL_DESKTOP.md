# Neri Classical Desktop

This Windows x64 build is a Classical Low Power flavor of NeriPlayer Desktop.

## Identity

- Product: `Neri Classical Desktop`
- Tauri identifier: `moe.ouom.neriplayer.classical.desktop`
- Target: `x86_64-pc-windows-msvc`
- Installers: NSIS `.exe` and Windows Installer `.msi`

The separate identifier keeps application data, credentials, cookies, protocol
registration, and single-instance handling isolated from an upstream NeriPlayer
Desktop installation.

## Classical Low Power Behavior

- Bilibili and Local playback remain the primary supported playback paths.
- Lyrics requests, matching, parsing, rendering, AMLL mounting, and lyric
  position loops are disabled.
- HyperBackground, WebGL, audio-reactive effects, waveform animation, and
  audio-level IPC are disabled.
- YouTube prewarm and periodic SIDTS refresh are disabled while idle.
- Listen Together does not automatically open a WebSocket; its explicit room
  actions are disabled in this flavor.
- Playback speed is 1.0x, EQ is off, normalization is off, gain is 0, and
  crossfade/fade effects are off regardless of an older persisted snapshot.
- The backend keeps the internal playback/SMTC/track-ended ticker, while
  `player:position` UI events are reduced to 250 ms in the foreground and
  1000 ms when minimized or hidden.

## Sync Compatibility

The sync implementation and wire schema are inherited from upstream. This
flavor does not change ProtoBuf field numbers, GZIP/Base64 encoding, tombstones,
tokens, three-way merge behavior, GitHub layout, or WebDAV layout. Android
sync compatibility must be validated with a real TEST playlist before release.

## Playback Marker Scope

Playback marker records are currently local-only. They are stored separately in
`playback-markers.json` using atomic writes. Its local tombstones only prevent a
deleted marker from returning during local Bilibili chapter refreshes or comment
imports; they are not remote-sync tombstones and do not define cross-device merge
behavior. Remote marker synchronization remains disabled until the Android/Desktop
marker sync specification is available.

## Build

```powershell
pnpm install
pnpm build
cargo check --locked --manifest-path src-tauri/Cargo.toml
pnpm tauri build --target x86_64-pc-windows-msvc --config src-tauri/tauri.windows.conf.json --features classical-low-power --bundles nsis msi
```

Do not commit credentials, cookies, access tokens, sync secrets, or generated
installer artifacts outside `dist/`.
