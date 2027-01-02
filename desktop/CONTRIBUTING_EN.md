[English](./CONTRIBUTING_EN.md) | [中文](./CONTRIBUTING.md)

## Contributing to Mov. Desktop

Thanks for contributing to Mov. Desktop. This document describes
**the actual current implementation of the desktop client** — keep it in
sync with the source code and runtime behavior.

> [!CAUTION]
> The desktop port is at an early stage: parts of this document and the
> README are placeholder text, implementations may be missing or
> unpolished, and in the worst case data may be corrupted. The
> repository may become unmaintained in the future — it is meant to be
> community-driven. When docs and code disagree, trust the code and fix
> the docs along the way.

---

### Scope

- Mov. Desktop uses **Tauri 2** and shares its sync protocol with Mov. for Android.
- Online content comes from **NetEase Cloud Music**, **QQ Music**,
  **Bilibili**, and **YouTube Music**.
- Data stays local by default; GitHub / WebDAV sync is **optional** and
  covers metadata (playlists, favorites, recent plays, stats), not media
  files.
- The cloud-sync data model and the Listen Together protocol **must stay
  compatible with the Android app** — this is the most important external
  constraint of this repository.
- The Listen Together server lives in `np-submodule/NeriPlayer-LTW` at the repository root and uses Cloudflare Workers and Durable Objects.

---

### Documentation Map

- `README.md` / `README_EN.md` — for users and new contributors:
  positioning, capability boundaries, install/build, sync, privacy.
- `CONTRIBUTING.md` / `CONTRIBUTING_EN.md` — for developers: real module
  boundaries, extension paths, testing, and PR requirements.
- `CODE_OF_CONDUCT.md` — community standards.
- `.github/ISSUE_TEMPLATE/`, `.github/PULL_REQUEST_TEMPLATE.md` —
  issue and PR templates.

If a behavior change affects user understanding, update the README; if it
affects extension paths, testing, or module boundaries, update
CONTRIBUTING.

---

### Development Environment

- **Node.js**: 20+ (macOS CI uses 22)
- **pnpm**: `9.15.9` (pinned; `corepack enable`)
- **Rust**: `1.95.0` (pinned by `rust-toolchain.toml`)
- **Tauri**: 2.x; **Vue**: 3.5; **Vite**: 6; **TypeScript**: 5.8
- **Version name format**: `<git-short-hash>.<MMddHHmm>` (Asia/Taipei)

Platform dependencies:

- **Windows**: Visual Studio C++ Build Tools, WebView2 runtime
- **macOS**: Xcode Command Line Tools
- **Linux** (Debian / Ubuntu 24.04+):
  ```bash
  sudo apt-get install -y build-essential pkg-config libwebkit2gtk-4.1-dev \
    libayatana-appindicator3-dev librsvg2-dev patchelf libasound2-dev \
    libdbus-1-dev libssl-dev libxdo-dev rpm file squashfs-tools
  ```

Notes:

- The repo depends on the `vendor/applemusic-like-lyrics` submodule
  (AMLL lyric components). Clone with `--recursive` or run
  `git submodule update --init --recursive`.
- The build reads the Git short commit for the version name — make sure
  Git is installed.
- `pnpm tauri` is forwarded through `scripts/run-tauri.mjs`, which
  injects `MOV_BUILD_EPOCH` so `src-tauri/build.rs` can generate a
  reproducible build timestamp.

---

### Quick Start

```bash
git clone --recursive https://github.com/restinnotes/Mov.git
cd Mov/desktop
pnpm install

pnpm tauri dev      # full app (Vite :1420 + Rust shell)
pnpm dev            # frontend only (no Tauri backend; IPC calls fail)
pnpm build          # vue-tsc type check + vite build -> dist/
pnpm tauri build    # production bundle -> src-tauri/target/release/bundle/
```

Rust backend (from `src-tauri/`):

```bash
cargo check          # fast type check
cargo build          # debug build
cargo clippy         # lint (zero warnings expected for delivery)
```

Sign in to platforms in Settings after the first launch. Tap the version
number **7 times** to unlock developer mode and the `Debug` page
(platform probes / live logs / crash reports / build info).

---

### Release Build

- Local: `pnpm tauri build`; bundles land in
  `src-tauri/target/release/bundle/` (Windows: `msi/` + `nsis/`;
  macOS: `dmg/`; Linux: `deb/` + `rpm/` + `appimage/`).
- On a Mac, run `pnpm install --frozen-lockfile` and `pnpm tauri build --bundles dmg -- --locked` in `desktop/` to build for the host architecture. With one DMG in the output directory, check it with `python3 scripts/verify-macos-dmg.py src-tauri/target/release/bundle/dmg/*.dmg "$(uname -m)"`.
- [Desktop macOS CI](../.github/workflows/desktop_macos.yml) tests and builds natively on Apple silicon and Intel for relevant pull requests and main-branch changes, or when manually dispatched. It uploads the DMGs without tagging or publishing a release. See the [desktop README](README_EN.md#macos-test-installer) for installation and signing details.
- On Linux, run `pnpm install --frozen-lockfile` and `NO_STRIP=true pnpm tauri build --bundles deb,rpm,appimage -- --locked` in `desktop/`, then verify the outputs with `python3 scripts/verify-linux-bundles.py src-tauri/target/release/bundle "$(uname -m | sed 's/aarch64/arm64/')"`. [Desktop Linux CI](../.github/workflows/desktop_linux.yml) tests and builds natively on `ubuntu-24.04` (`x86_64`) and `ubuntu-24.04-arm` (`arm64`) and uploads `.deb`, `.rpm`, and `.AppImage` artifacts.

Security reminders:

- Never commit cookies, tokens, passwords, or other secrets.
- Never paste full authorization data into issues/PRs.
- Full-config exports contain platform authorization and sync
  credentials — they must not be attached publicly.

---

### Project Layout

Two processes communicate over Tauri's IPC bridge; the frontend never
talks to music platforms directly.

#### Frontend (`src/`)

- `main.ts` — app entry and the route table (all pages lazy-loaded); the
  main window starts hidden and is shown after Vue mounts to avoid a
  white flash.
- `stores/` — `player.ts` manages playback, queue, and progress. `movWorkspace.ts`
  controls the player and side panel. `settings.ts` persists preferences.
  `listenTogether/` handles the Listen Together protocol and data mapping.
- `views/` — route-level pages: Home / Explore / Library / Settings /
  Downloads / Recent / PlaybackStats / Debug, plus per-platform
  playlist, album, and artist detail pages.
- `components/` — `App.vue` mounts `mov/MovFooter.vue` and loads
  `mov/MovListenView.vue` when the user expands the player.
  `mov/MovRail.vue`, `mov/MovTopBar.vue`, and `mov/MovSidePanel.vue` provide
  navigation, the top bar, and the side panel. See `QueuePanel.vue` for the queue.
- `modules/` — `playback/` handles the queue and playback requests.
  `classical/` handles classical search and recognition. `shortcuts/` manages
  keyboard shortcuts. See `scripts/test-*.mjs` for related tests.
- `i18n/` — `zh-CN` (fallback) / `zh-TW` / `en` / `ja`.
- `utils/`, `composables/` — cover caching, log redaction, multi-select,
  drag reordering, and locating the current track.

#### Backend (`src-tauri/src/`)

- `main.rs` — the single `generate_handler![...]` registration point,
  event ticker, media-key channel, single-instance plugin, and runtime
  decoration removal (macOS keeps the native Overlay title bar).
- `state.rs` — `AppState`: player engine, play queue, a rebuildable
  shared `reqwest::Client` (proxy-bypass toggle), shared cookie jar,
  per-platform auth, the Listen Together session, and the download-task
  registry; `TrackInfo` / `TrackSource` are the canonical track types
  across the IPC boundary.
- `commands/*_cmd.rs` — command implementations grouped by domain:
  player / library / search / lyrics / settings / auth / recommend /
  sync / download / listen_together / stats / storage / image / debug.
- `audio/` — `player.rs` (`PlayerEngine`: play/seek/fades/crossfades),
  `queue.rs` (shuffle/repeat), `effects.rs` (5-band EQ, loudness
  normalization, loudness gain), `growing.rs` (progressive buffering),
  `remote.rs` (Range streaming), `analyzer.rs` (audio level),
  `media_session.rs` (SMTC/MPRIS).
- `api/` — `netease/` (`crypto.rs`: WEAPI/EAPI/linuxapi), `qq/`,
  `bilibili/` (`wbi.rs`: WBI signing), `youtube/`
  (session/playback/refresh), `lrclib.rs`, `transport.rs`.
- `auth/` — cookie storage, auth state models, `youtube_hash.rs`
  (SAPISIDHASH).
- `sync/` — `models.rs` (payloads), `proto_models.rs` (ProtoBuf models
  tag-aligned with Android), `merge.rs` (three-way merge),
  `serializer.rs` (JSON / data-saver), `github_api.rs`,
  `webdav_api.rs`, `manager.rs`.
- `listen_together/` — `protocol.rs` (events and models), `session.rs`,
  `ws_client.rs`.
- `library/` (local scanning, playlist storage), `lyrics/` (multi-source
  lyric manager and parser), `settings/`, `stats/`, `logging/`.
- `security.rs` — credential storage: app-side encrypted files in
  Release, plaintext files at random paths in Debug; legacy keychain
  entries migrate on first read.
- `fsutil.rs` — atomic-write helper (temp file + rename); all local data
  persistence must go through it.

---

### IPC Contract

- Adding a command touches three places: the implementation in
  `commands/*_cmd.rs`, registration in `main.rs`
  `generate_handler![...]`, and the frontend caller. The registration
  list is the single source of truth for the IPC surface.
- Frontend calls `invoke('command_name', { camelCaseArgs })`; Tauri maps
  camelCase JS args to snake_case Rust params. Keep payload field naming
  consistent with existing conventions (structs mostly use
  `#[serde(rename_all = "camelCase")]`) — mismatches drop fields
  silently, which has bitten playback-stats payloads before.
- Backend-to-frontend communication is events only (`app.emit(...)`);
  never make the frontend poll. See README "Processes and IPC" for the
  current event list.

---

### Quality Guardrails

Protect these paths before submitting:

- **Player commands must not block the IPC thread**: every operation in
  `player_cmd.rs` that touches the `PlayerEngine` lock must go through
  `run_player_blocking`. Taking the lock directly inside an async
  command has caused 30-second UI freezes.
- **Playback generations and seek adoption**: playback requests and seek
  results carry a generation; changes to the playback path must never
  let a stale request overwrite a newer one.
- **Signing/crypto must match exactly**: WEAPI / EAPI / linuxapi, WBI,
  and SAPISIDHASH are the fragile parts of platform requests — match
  the existing scheme precisely.
- **Sync compatibility is a hard constraint**: `proto_models.rs` tags
  align one-to-one with Android `SyncDataModels.kt` `@ProtoNumber`s —
  **changing a tag breaks cross-device sync**; `merge.rs` is a
  three-way merge and must not degrade to last-write-wins; remote
  snapshots must tolerate missing fields from older versions.
- **Listen Together protocol compatibility**: protocol changes must stay
  compatible with both the Android client and the Worker server;
  nicknames allow Chinese characters, letters, and digits
  (**no hyphens** — the server sanitizes them); never expose stream
  URLs when `shareAudioLinks=false`.
- **Atomic writes for local data**: all JSON persistence goes through
  `fsutil.rs`; never `fs::write` over user data directly.
- **UI state changes must animate**: a hard UX requirement of this
  project — any visible state switch (pages, panels, covers, theme
  colors) needs a transition, no hard cuts; cover loading uses a
  peek-first pattern (probe the cache before rendering) to avoid
  placeholder flashes.
- **Credentials and logs**: credentials only go through `security.rs`;
  log output passes the sanitizer — never log cookies, tokens, or
  signed URL parameters.

---

### Extension Paths

#### 1. Adding an IPC command

1. Implement `#[tauri::command]` in the matching
   `src-tauri/src/commands/*_cmd.rs` (create the file and export it in
   `commands/mod.rs` for a new domain).
2. Register it in `main.rs` `generate_handler![...]`.
3. Wrap the `invoke` call in the corresponding Pinia store — components
   never call `invoke` directly.
4. Align payload types on both sides (camelCase ↔ snake_case).

#### 2. Adding a streaming/search platform

1. Model on `api/bilibili/` or `api/youtube/`: create
   `api/<platform>/client.rs` with signing/crypto isolated in its own
   file.
2. Extend auth state in `auth/state.rs`; reuse the WebView login flow in
   `auth_cmd.rs` for cookie capture.
3. Wire search into the platform dispatch in `search_cmd.rs`; wire
   streaming into the `get_*_url` family in `settings_cmd.rs`.
4. Add the platform tab and route pages in Explore / Library.
5. Keep downloads, lyrics, covers, and stats mappings cleanly bounded.

#### 3. Adding a setting

1. Register the key, type, and default in `src/stores/settings.ts`.
2. Put the UI in the matching section of `SettingsView.vue`.
3. Settings that affect backend behavior go through existing commands
   (like `set_bypass_proxy`) — don't invent a second persistence
   channel.
4. Mind the `formatVersion` migration logic; old configs must upgrade
   losslessly.

#### 4. Changing Now Playing

1. Trace opening and closing through `openNowPlaying` and `closeNowPlaying` in `src/App.vue`.
2. Edit the expanded player in `src/components/mov/MovListenView.vue` and the bottom bar in `MovFooter.vue`.
3. Check that both views show the same track, position, and playback state when expanding, collapsing, and changing tracks.
4. Run `pnpm test:player-state` and `pnpm test:playback-request` after changing playback state or request handling.
#### 5. Changing GitHub / WebDAV sync

1. Understand `sync/models.rs` and `sync/proto_models.rs` first;
   **ProtoBuf tags are append-only**, and new fields must tolerate
   missing-field payloads from old JSON and ProtoBuf data.
2. Merge logic is in `sync/merge.rs` (three-way + causal tokens). When
   changing delete/restore semantics, self-test the alternating
   scenario: desktop writes → Android reads → Android writes → desktop
   reads.
3. Credentials go through `security.rs`, never back into plaintext
   config.

#### 6. Changing Listen Together

1. Client logic lives in `src-tauri/src/listen_together/` and
   `src/stores/listenTogether/`; both protocol models must change
   together.
2. Server constraints (6-char room codes, 1-24-char hyphen-free
   nicknames, event semantics) are defined by the Worker — don't fix
   only the UI validation.
3. Related tests: `pnpm test:listen-together-mapper` and
   `node scripts/test-listen-together-protocol.mjs`.

---

### Testing & PR

Correctness gates for this repo:

1. Frontend type check + build (required):
   ```bash
   pnpm build
   ```
2. Backend type check (required) and lint (recommended, zero warnings):
   ```bash
   cargo check --manifest-path src-tauri/Cargo.toml --locked
   cargo clippy --manifest-path src-tauri/Cargo.toml
   ```
3. Pure-logic test scripts (Node, no build needed; run what you touched):
   ```bash
   pnpm test:player-state
   pnpm test:playback-request
   pnpm test:playback-source
   pnpm test:track-cover
   pnpm test:lyrics-format
   pnpm test:lyric-offset
   pnpm test:lyrics-request
   pnpm test:listen-together-mapper
   pnpm test:youtube-playlist-parse
   pnpm test:bilibili-cover-cache
   node scripts/playback-queue.test.mjs
   node scripts/test-listen-together-protocol.mjs
   node scripts/test-now-playing-background.mjs
   ```
4. For behavior changes in playback, login, downloads, or sync, verify
   manually on at least one desktop platform and state the platform and
   scenarios in the PR.
5. When touching pure logic in `modules/`, add or update the matching
   `scripts/test-*.mjs`; register new scripts as `test:*` entries in
   `package.json`.

A PR should include (template at `.github/PULL_REQUEST_TEMPLATE.md`):

- Motivation and key implementation points
- Risk and compatibility impact (especially cross-device sync / Listen
  Together protocol)
- Verification commands actually run, with results
- Screenshots or recordings for UI changes

Do not commit:

- Build artifacts (`dist/`, `src-tauri/target/`), local IDE config
- Authorization cookies, tokens, full-config backups, personal data
- Anything under `.report/` or `docs-private/`

Commit messages follow Conventional Commits, e.g.
`feat(player): ...`, `fix(sync): ...`, `docs: ...`.

---

### Legal & License

- The project is for learning and research only; do not use it for
  illegal purposes.
- This project is licensed under **MIT**; by contributing you agree to
  distribute your changes under MIT.
- The `vendor/applemusic-like-lyrics` submodule follows its own license.
- The Android repository is GPL-3.0; the two repos are licensed
  independently. When porting behavior from Android (Kotlin →
  Rust/TS rewrites), align behavior — do not copy GPL-covered
  implementation text directly.

---

### Communication

- [Issues](https://github.com/restinnotes/Mov/issues): bugs,
  feature requests, discussion
- [README_EN.md](./README_EN.md): features and usage
- [CODE_OF_CONDUCT.md](./CODE_OF_CONDUCT.md): community standards

For larger structural changes (especially anything touching the sync
data model or the Listen Together protocol), open an issue first to
align on direction.

