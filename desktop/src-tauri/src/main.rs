#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use mov_desktop::audio::analyzer::SharedAudioLevel;
use mov_desktop::audio::media_session::{MediaAction, MediaSessionController};
use mov_desktop::auth;
use mov_desktop::classical::ClassicalLowPower;
use mov_desktop::commands::{
    auth_cmd, download_cmd, image_cmd, library_cmd, listen_together_cmd, lyrics_cmd, player_cmd,
    community_cmd, recommend_cmd, search_cmd, settings_cmd, source_cmd, stats_cmd, storage_cmd, sync_cmd, debug_cmd, marker_cmd,};
use mov_desktop::state::AppState;
use std::sync::mpsc;
use std::time::Duration;
use tauri::{Emitter, Manager};

#[cfg(windows)]
mod taskbar_icon;
#[cfg(target_os = "macos")]
mod macos_native;
#[cfg(target_os = "linux")]
mod linux_native;
#[cfg(any(target_os = "macos", target_os = "linux", test))]
mod open_inbox;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum PlaybackFinishState {
    None,
    Ended,
    Stalled,
}

fn classify_playback_finish(
    finished_flag: bool,
    was_playing: bool,
    position_ms: u64,
    duration_ms: u64,
) -> PlaybackFinishState {
    if !finished_flag || !was_playing || position_ms <= 500 {
        return PlaybackFinishState::None;
    }

    // 流式内容可能没有 Content-Length，duration 为 0 时 EOF 就是正常结束。
    // 只有已知时长且明显不在结尾才作为中段断流恢复
    if duration_ms == 0
        || position_ms.saturating_add(5_000) >= duration_ms
        || position_ms.saturating_mul(100) / duration_ms >= 98
    {
        PlaybackFinishState::Ended
    } else {
        PlaybackFinishState::Stalled
    }
}

fn main() {
    // 崩溃收集必须最早安装：之后任何线程 panic 都会把现场落盘
    mov_desktop::logging::install_panic_hook(env!("CARGO_PKG_VERSION"));
    // 强制 WebView2 (Chromium) 启用 GPU 硬件加速
    // 仅 Windows 生效：WEBVIEW2_* 对 macOS 的 WKWebView、Linux 的 WebKitGTK 均为 no-op
    #[cfg(target_os = "windows")]
    std::env::set_var("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS",
        "--enable-gpu --enable-gpu-rasterization --enable-zero-copy --enable-features=CanvasOopRasterization");

    // WebKitGTK 的 DMABUF 渲染在 Nvidia 私有驱动与虚拟机上有已知的白屏/
    // WebGL 失效问题，而本应用重度依赖 WebGL 背景。取舍：禁用 DMABUF 牺牲
    // 少量合成性能，换取这类环境下能正常显示。用户已显式设置时尊重用户选择
    #[cfg(target_os = "linux")]
    if std::env::var_os("WEBKIT_DISABLE_DMABUF_RENDERER").is_none() {
        std::env::set_var("WEBKIT_DISABLE_DMABUF_RENDERER", "1");
    }

    // 在其余插件之前初始化统一日志：启动期直接读取持久化设置决定
    // 是否写文件与日志级别（此时尚无 app handle）
    let log_cfg = mov_desktop::logging::load_bootstrap_config();

    let builder = tauri::Builder::default();
    #[cfg(target_os = "macos")]
    let builder = builder
        .manage(macos_native::NativeState::default())
        .menu(macos_native::menu)
        .on_menu_event(macos_native::on_menu_event);
    #[cfg(target_os = "linux")]
    let builder = builder.manage(linux_native::LinuxNativeState::default());

    builder
        // 单实例保护必须最先注册：双实例会共享 deviceId 与 causal counter，
        // 重复发号 token 造成跨设备同步静默数据损坏，playlists/stats 等
        // 落盘文件也会互相覆盖。二次启动改为聚焦已有窗口
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            #[cfg(target_os = "macos")]
            macos_native::second_instance(app, _args, &_cwd);
            #[cfg(target_os = "linux")]
            linux_native::second_instance(app, _args, &_cwd);
            #[cfg(not(any(target_os = "macos", target_os = "linux")))]
            if let Some(win) = app.get_webview_window("main") {
                let _ = win.unminimize();
                let _ = win.show();
                let _ = win.set_focus();
            }
        }))
        .plugin(mov_desktop::logging::build_plugin(
            log_cfg.log_to_file,
            log_cfg.level,
        ))
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_store::Builder::new().build())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_clipboard_manager::init())
        .manage(AppState::new())
        .setup(|app| {
            let handle = app.handle().clone();

            // macOS 使用原生红绿灯（Overlay 标题栏）；Windows/Linux 移除原生装饰，
            // 由前端 TitleBar.vue 自绘窗口控制。配置里 decorations 默认为 true 以
            // 启用 macOS 的 titleBarStyle Overlay，其余平台在此运行时关闭。
            #[cfg(not(target_os = "macos"))]
            if let Some(win) = app.get_webview_window("main") {
                let _ = win.set_decorations(false);
                #[cfg(windows)]
                taskbar_icon::apply(&win, win.scale_factor().unwrap_or(1.0));
            }

            // macOS: 挂载空 NSToolbar 并启用 Unified 工具栏样式（macOS 11+），
            // 由 AppKit 将标题栏加高到约 52pt 并把红绿灯垂直居中，与前端
            // 52px 的 CSS 标题栏对齐；全屏进出时按钮位置由系统自动管理，
            // 无需 tao 的 traffic_light_inset 手动平移
            #[cfg(target_os = "macos")]
            if let Some(win) = app.get_webview_window("main") {
                use objc2::{available, MainThreadMarker, MainThreadOnly};
                use objc2_app_kit::{
                    NSTitlebarSeparatorStyle, NSToolbar, NSWindow, NSWindowTitleVisibility,
                    NSWindowToolbarStyle,
                };

                if available!(macos = 11.0) {
                    if let Ok(ns_window_ptr) = win.ns_window() {
                        // Tauri 的 setup 钩子在 macOS 上运行于主线程
                        let mtm = MainThreadMarker::new()
                            .expect("setup 必须在主线程执行");
                        let ns_window = unsafe { &*ns_window_ptr.cast::<NSWindow>() };
                        let toolbar = NSToolbar::init(NSToolbar::alloc(mtm));
                        ns_window.setToolbar(Some(&toolbar));
                        ns_window.setToolbarStyle(NSWindowToolbarStyle::Unified);
                        // 去掉工具栏底部的系统分隔线, 由前端自行绘制标题栏视觉
                        ns_window.setTitlebarSeparatorStyle(NSTitlebarSeparatorStyle::None);
                        // Overlay 已设置透明标题栏与隐藏标题, 此处显式兜底防止被覆盖
                        ns_window.setTitlebarAppearsTransparent(true);
                        ns_window.setTitleVisibility(NSWindowTitleVisibility::Hidden);
                    }
                }
            }

            // 启动即恢复运行时语言与平台翻译偏好
            if let Ok(loaded) = mov_desktop::settings::store::load_settings(&handle) {
                settings_cmd::apply_runtime_settings(&loaded.settings);
            }

            // LaunchServices sends Opened events; direct launches / Linux .desktop %U use argv.
            #[cfg(target_os = "macos")]
            macos_native::initial_arguments(&handle);
            #[cfg(target_os = "linux")]
            linux_native::initial_arguments(&handle);

            // 恢复持久化的登录 Cookie
            {
                let state = handle.state::<AppState>();
                let saved_auth = auth::cookies::load_auth(&handle);
                auth::cookies::inject_all(&state.cookie_jar, &saved_auth);
                *state.auth.lock() = saved_auth;
            }

            // 启动即一次性预热 YouTube visitorData（零轮询、单次异步），消除首首 YouTube 播放冷解析等待
            tauri::async_runtime::spawn(async {
                mov_desktop::api::youtube::playback::prewarm_visitor_data().await;
            });

            // 启动即主动保鲜一次 YouTube 会话, 让长期空闲的登录在首次使用前完成 cookie 轮换
            if !ClassicalLowPower::is_youtube_prewarm_disabled() {
                {
                    let handle_yt = handle.clone();
                    tauri::async_runtime::spawn(async move {
                        let state = handle_yt.state::<AppState>();
                        auth_cmd::maybe_refresh_youtube_session(&handle_yt, state.inner(), true).await;
                    });
                }

                // 进程长时间保持运行时也要定期触发 SIDTS 主动轮换, 不能只依赖启动或下一次页面访问
                {
                    let handle_yt = handle.clone();
                    tauri::async_runtime::spawn(async move {
                        let mut interval = tokio::time::interval(Duration::from_secs(300));
                        interval.tick().await;
                        loop {
                            interval.tick().await;
                            let state = handle_yt.state::<AppState>();
                            auth_cmd::maybe_refresh_youtube_session(&handle_yt, state.inner(), false)
                                .await;
                        }
                    });
                }
            }

            log::info!(
                target: "MovDesktop",
                "ClassicalLowPower initialized: enabled={}, audio_level_disabled={}, lyrics_disabled={}, youtube_prewarm_disabled={}",
                ClassicalLowPower::is_enabled(),
                ClassicalLowPower::is_audio_level_disabled(),
                ClassicalLowPower::is_lyrics_disabled(),
                ClassicalLowPower::is_youtube_prewarm_disabled()
            );

            // 启动时迁移同步 Token 和 WebDAV 密码到当前构建的凭据存储
            sync_cmd::initialize_secure_storage(&handle);

            // 初始化系统媒体会话 (SMTC / MPRIS)
            let (media_action_tx, media_action_rx) = mpsc::channel::<MediaAction>();

            // 获取 HWND（Windows 必需）
            #[cfg(not(target_os = "macos"))]
            let hwnd: Option<*mut std::ffi::c_void> = {
                #[cfg(target_os = "windows")]
                {
                    use raw_window_handle::{HasWindowHandle, RawWindowHandle};
                    let result = app.get_webview_window("main").and_then(|w| {
                        let handle = w.window_handle().ok()?;
                        if let RawWindowHandle::Win32(h) = handle.as_raw() {
                            Some(h.hwnd.get() as *mut std::ffi::c_void)
                        } else {
                            None
                        }
                    });
                    result
                }
                #[cfg(not(target_os = "windows"))]
                {
                    None
                }
            };

            #[cfg(not(target_os = "macos"))]
            let media_session = MediaSessionController::new(hwnd, media_action_tx);
            #[cfg(target_os = "macos")]
            let media_session = MediaSessionController::new(handle.clone(), media_action_tx);
            if media_session.is_none() {
                log::warn!(target: "media_session", "系统媒体会话不可用（非致命）");
            }

            // 后台定时器：每 200ms 推送播放位置 + 媒体会话同步
            let handle_ticker = handle.clone();
            std::thread::spawn(move || {
                let mut last_ended = false;
                let mut last_stalled = false;
                let mut last_logged_playing: Option<bool> = None;
                let mut last_position_emit = std::time::Instant::now();
                // 缓存上次发送给 media session 的完整元数据，避免重复设置，同时捕获同 ID 标题/封面变化
                let mut last_media_metadata: Option<mov_desktop::state::MediaMetadataMirror> = None;
                let mut last_paused_position = None;
                let mut last_media_position = None;
                let mut last_cookie_sync = std::time::Instant::now();
                let mut last_media_update = std::time::Instant::now();
                let mut ticker_interval = Duration::from_millis(500);
                let emit_media_action = |action: MediaAction| match action {
                    MediaAction::Play => {
                        let _ = handle_ticker.emit("media:play", ());
                    }
                    MediaAction::Pause => {
                        let _ = handle_ticker.emit("media:pause", ());
                    }
                    MediaAction::Toggle => {
                        let _ = handle_ticker.emit("media:toggle", ());
                    }
                    MediaAction::Next => {
                        let _ = handle_ticker.emit("media:next", ());
                    }
                    MediaAction::Previous => {
                        let _ = handle_ticker.emit("media:previous", ());
                    }
                    MediaAction::SeekTo(ms) => {
                        let _ = handle_ticker.emit(
                            "media:seek-requested",
                            serde_json::json!({ "positionMs": ms }),
                        );
                    }
                    MediaAction::Raise => {
                        if let Some(win) = handle_ticker.get_webview_window("main") {
                            let _ = win.unminimize();
                            let _ = win.show();
                            let _ = win.set_focus();
                        }
                    }
                };

                loop {
                    // 用 recv_timeout 替代固定 200ms sleep：
                    // 1) 媒体键零延迟即时唤醒；2) 空闲/暂停时自动放宽至 500ms 减少 60% 线程唤醒
                    match media_action_rx.recv_timeout(ticker_interval) {
                        Ok(action) => {
                            emit_media_action(action);
                            while let Ok(more) = media_action_rx.try_recv() {
                                emit_media_action(more);
                            }
                        }
                        Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {}
                        Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => {
                            std::thread::sleep(ticker_interval);
                        }
                    }

                    let state = handle_ticker.state::<AppState>();

                    // 每 60s 回收一次服务端轮换的 Cookie
                    if last_cookie_sync.elapsed() >= Duration::from_secs(60) {
                        last_cookie_sync = std::time::Instant::now();
                        auth_cmd::persist_rotated_cookies(&handle_ticker, state.inner());
                    }

                    // 快速快照（锁持有 <1μs）
                    let snapshot = {
                        let player = state.player.lock();
                        if player.current_path.is_none() {
                            last_paused_position = None;
                            last_media_position = None;
                            last_ended = false;
                            ticker_interval = Duration::from_millis(500);
                            // 空闲时也更新 media session 状态
                            if last_media_metadata.is_some() {
                                if let Some(ref ms) = media_session {
                                    ms.stop();
                                }
                                last_media_metadata = None;
                            }
                            continue;
                        }
                        (
                            player.is_playing,
                            player.position_ms(),
                            player.duration_ms,
                            player.loaded_generation().unwrap_or(0),
                            player.shared_audio_level.clone(),
                            #[cfg(target_os = "macos")]
                            player.speed,
                        )
                    }; // <- 锁在此释放

                    #[cfg(not(target_os = "macos"))]
                    let (snap_playing, snap_pos, snap_dur, snap_generation, shared_level) = snapshot;
                    #[cfg(target_os = "macos")]
                    let (snap_playing, snap_pos, snap_dur, snap_generation, shared_level, snap_speed) = snapshot;
                    ticker_interval = if snap_playing {
                        Duration::from_millis(200)
                    } else {
                        Duration::from_millis(500)
                    };

                    if last_logged_playing != Some(snap_playing) {
                        last_logged_playing = Some(snap_playing);
                        log::info!(
                            target: "MovDesktop",
                            "StateChanged: isPlaying={}, positionMs={}, durationMs={}, generation={}",
                            snap_playing,
                            snap_pos,
                            snap_dur,
                            snap_generation
                        );
                    }

                    // 自适应进度发射：探测窗口前后台/最小化状态，后台大幅放宽 IPC 避免高频唤醒
                    let is_minimized_or_hidden = handle_ticker
                        .get_webview_window("main")
                        .map(|w| w.is_minimized().unwrap_or(false) || !w.is_visible().unwrap_or(true))
                        .unwrap_or(false);

                    let position_emit_interval = if is_minimized_or_hidden {
                        Duration::from_millis(1000)
                    } else {
                        Duration::from_millis(250)
                    };

                    if last_position_emit.elapsed() >= position_emit_interval {
                        last_position_emit = std::time::Instant::now();
                        // 发射事件（无锁）
                        let paused = (!snap_playing).then_some((snap_generation, snap_pos, snap_dur));
                        if snap_playing || paused != last_paused_position {
                            last_paused_position = paused;
                            let _ = handle_ticker.emit(
                                "player:position",
                                serde_json::json!({
                                    "positionMs": snap_pos,
                                    "durationMs": snap_dur,
                                    "isPlaying": snap_playing,
                                    "requestGeneration": snap_generation,
                                }),
                            );
                        }
                    }

                    if SharedAudioLevel::is_runtime_enabled() && snap_playing {
                        if let Some((level, beat)) = SharedAudioLevel::try_snapshot(&shared_level) {
                            let _ = handle_ticker.emit(
                                "player:audio-level",
                                serde_json::json!({
                                    "level": level,
                                    "beat": beat,
                                }),
                            );
                        }
                    }

                    // 媒体会话同步（每 1s）
                    if let Some(ref ms) = media_session {
                        // 元数据来源改为前端镜像: PlayQueue 从不被前端填充, 读它使
                        // SMTC/MPRIS 永远拿不到曲目信息（PB-01）
                        let current_meta = state.media_metadata.lock().clone();
                        if let Some(meta) = current_meta {
                            // On Bilibili, parts may share an ID but have different titles/artwork.
                            if !meta.id.is_empty() && last_media_metadata.as_ref() != Some(&meta) {
                                ms.update_metadata(
                                    &meta.title,
                                    &meta.artist,
                                    &meta.album,
                                    meta.cover_url.as_deref(),
                                    meta.duration_ms,
                                );
                                last_media_metadata = Some(meta);
                            }
                        }

                        if last_media_update.elapsed() >= Duration::from_secs(1) {
                            last_media_update = std::time::Instant::now();
                            let position = (snap_generation, snap_playing, snap_pos);
                            if snap_playing || last_media_position != Some(position) {
                                #[cfg(not(target_os = "macos"))]
                                ms.update_playback(snap_playing, snap_pos);
                                #[cfg(target_os = "macos")]
                                ms.update_playback(snap_playing, snap_pos, snap_speed);
                                last_media_position = Some(position);
                            }
                        }
                    }

                    // 慢检测：暂停态或开播 500ms 内 classify_playback_finish 必返回 None，
                    // 直接跳过 QueryEmpty 跨线程消息，避免暂停期间持续唤醒音频线程
                    if !snap_playing || snap_pos <= 500 {
                        last_stalled = false;
                        last_ended = false;
                    } else {
                        let (finished_rx, position_ms, duration_ms, was_playing) = {
                            let player = state.player.lock();
                            (
                                player.begin_finished_query(),
                                player.position_ms(),
                                player.duration_ms,
                                player.is_playing,
                            )
                        }; // <- 锁在此释放，下面的等待不再挡住其他 player 命令
                        let finished_flag = finished_rx
                            .map(|rx| {
                                rx.recv_timeout(Duration::from_millis(100)).unwrap_or(false)
                            })
                            .unwrap_or(false);
                        let finish_state = classify_playback_finish(
                            finished_flag,
                            was_playing,
                            position_ms,
                            duration_ms,
                        );
                        let finished = finish_state == PlaybackFinishState::Ended;
                        // 曲中断流/解码饿死/DeviceLost 重建失败不能当播完静默卡死，
                        // 发独立 stalled 事件让前端从当前位置重试
                        let stalled = finish_state == PlaybackFinishState::Stalled;
                        if stalled && !last_stalled {
                            last_stalled = true;
                            let stalled_generation = {
                                let player = state.player.lock();
                                player.loaded_generation().unwrap_or(0)
                            };
                            let _ = handle_ticker.emit(
                                "player:playback-stalled",
                                serde_json::json!({
                                    "positionMs": position_ms,
                                    "requestGeneration": stalled_generation,
                                }),
                            );
                        } else if !stalled {
                            last_stalled = false;
                        }
                        if finished && !last_ended {
                            last_ended = true;
                            let ended_generation = {
                                let mut player = state.player.lock();
                                let generation = player.loaded_generation().unwrap_or(0);
                                player.mark_ended();
                                generation
                            };
                            let _ = handle_ticker.emit(
                                "player:track-ended",
                                serde_json::json!({
                                    "requestGeneration": ended_generation,
                                }),
                            );
                        } else if !finished {
                            last_ended = false;
                        }
                    }
                }
            });

            Ok(())
        })
        .invoke_handler({
            // 安全护栏：Tauri 无条件向每个 webview（含加载第三方远端页面的登录窗口）注入
            // IPC 脚本，且应用自定义命令不经 ACL 校验。仅放行主窗口调用命令，阻止登录页
            // （music.163.com / passport.bilibili.com / accounts.google.com）上的任意 JS
            // 越权调用 save_file_bytes 等命令写/读任意文件或导出凭据
            let app_handler: Box<
                dyn Fn(tauri::ipc::Invoke<tauri::Wry>) -> bool + Send + Sync + 'static,
            > = Box::new(tauri::generate_handler![
            player_cmd::trace_playback_ui,
            player_cmd::begin_playback_request,
            player_cmd::play_file,
            player_cmd::play_cached_audio,
            player_cmd::play_cached_audio_candidates,
            player_cmd::play_url,
            player_cmd::play_url_fast,
            player_cmd::play_url_streaming,
            player_cmd::pause,
            player_cmd::resume,
            player_cmd::toggle_play_pause,
            player_cmd::set_volume,
            player_cmd::set_track_gain,
            player_cmd::set_normalization_gain,
            player_cmd::get_cached_loudness,
            player_cmd::save_loudness_metadata,
            player_cmd::analyze_track_loudness,
            player_cmd::seek,
            player_cmd::stop,
            player_cmd::set_speed,
            player_cmd::set_loudness_gain,
            player_cmd::set_normalize_volume,
            player_cmd::set_equalizer,
            player_cmd::reset_audio_effects,
            player_cmd::pause_with_fade,
            player_cmd::resume_with_fade,
            player_cmd::crossfade_url,
            player_cmd::crossfade_url_fast,
            player_cmd::crossfade_url_streaming,
            player_cmd::crossfade_file,
            player_cmd::get_player_state,
            player_cmd::update_media_metadata,
            player_cmd::next_track,
            player_cmd::prev_track,
            player_cmd::set_queue,
            player_cmd::toggle_shuffle,
            player_cmd::cycle_repeat,
            #[cfg(target_os = "macos")]
            macos_native::macos_take_open_files,
            #[cfg(target_os = "macos")]
            macos_native::macos_complete_quit,
            #[cfg(target_os = "linux")]
            linux_native::linux_take_open_files,
            library_cmd::scan_music_directory,
            library_cmd::list_playlists,
            library_cmd::create_playlist,
            library_cmd::delete_playlist,
            library_cmd::rename_playlist,
            library_cmd::update_playlist_cover,
            library_cmd::get_playlist_detail,
            library_cmd::get_playlist_tracks,
            library_cmd::add_to_playlist,
            library_cmd::add_tracks_to_playlist,
            library_cmd::remove_from_playlist,
            library_cmd::remove_tracks_from_playlist,
            library_cmd::reorder_playlist_tracks,
            library_cmd::update_playlist_track,
            library_cmd::list_favorite_playlists,
            search_cmd::search,
            search_cmd::search_netease_albums,
            search_cmd::search_netease_artists,
            search_cmd::search_bilibili_page,
            image_cmd::fetch_bilibili_cover,
            lyrics_cmd::parse_lrc_content,
            lyrics_cmd::load_lyrics_file,
             lyrics_cmd::fetch_lyrics,
             marker_cmd::get_playback_markers,
             marker_cmd::add_playback_marker,
             marker_cmd::update_playback_marker,
             marker_cmd::delete_playback_marker,
             marker_cmd::replace_view_point_markers,
             marker_cmd::get_bilibili_view_point_markers,
             marker_cmd::get_bilibili_marker_comment_candidates,
             marker_cmd::add_imported_markers,
             source_cmd::get_bili_source_info,
            source_cmd::get_bili_uploader_profile,
            source_cmd::get_bili_uploader_videos,
             source_cmd::get_bili_chapters,
             source_cmd::get_bili_comments,
             source_cmd::get_bili_comment_replies,
             source_cmd::send_bili_comment,
             source_cmd::get_netease_comments,
             source_cmd::get_netease_comment_replies,
             source_cmd::send_netease_comment,
             source_cmd::get_qq_comments,
             source_cmd::send_qq_comment,
             source_cmd::get_bili_video_pages,
            settings_cmd::get_settings,
            settings_cmd::save_settings,
            settings_cmd::set_audio_reactive_active,
            settings_cmd::get_app_data_dir,
            settings_cmd::get_log_dir,
            settings_cmd::get_netease_song_url,
            settings_cmd::get_qq_song_url,
            mov_desktop::api::qq::catalog::qq_account,
            mov_desktop::api::qq::catalog::qq_browse,
            mov_desktop::api::qq::catalog::get_search_entitlements,
            auth_cmd::login_qq,
            settings_cmd::get_bili_audio_url,
            settings_cmd::get_youtube_audio_url,
            settings_cmd::save_file_bytes,
            settings_cmd::set_bypass_proxy,
            settings_cmd::get_build_info,
            settings_cmd::probe_platform_connectivity,
            debug_cmd::get_recent_logs,
            debug_cmd::export_debug_report,
            debug_cmd::reveal_in_file_manager,
            debug_cmd::list_crash_reports,
            debug_cmd::read_crash_report,
            debug_cmd::clear_crash_reports,
            debug_cmd::debug_trigger_crash,
            storage_cmd::get_storage_usage,
            storage_cmd::clear_storage_cache,
            auth_cmd::login_netease,
            auth_cmd::login_bilibili,
            auth_cmd::login_youtube,
            auth_cmd::login_with_cookies,
            auth_cmd::refresh_youtube_profile,
            auth_cmd::check_auth_status,
            auth_cmd::get_debug_cookie_storage_status,
            auth_cmd::clear_debug_cookie_storage,
            auth_cmd::logout,
            recommend_cmd::get_recommended_playlists,
            recommend_cmd::get_recommended_songs,
            recommend_cmd::get_user_playlists,
            recommend_cmd::get_user_account,
            recommend_cmd::get_home_feed,
            recommend_cmd::get_high_quality_playlists,
            recommend_cmd::get_high_quality_tags,
            recommend_cmd::like_song,
            recommend_cmd::get_liked_song_ids,
            recommend_cmd::get_album_detail,
            recommend_cmd::get_netease_artist_detail,
            recommend_cmd::get_netease_artist_albums,
            recommend_cmd::get_netease_artist_songs,
            recommend_cmd::get_netease_song_detail,
            recommend_cmd::get_user_stared_albums,
            recommend_cmd::get_bili_fav_folder_info,
            recommend_cmd::get_bili_favorite_items,
            recommend_cmd::get_bili_music_updates,
            recommend_cmd::get_bili_classical_radar,
            recommend_cmd::validate_auth,
            recommend_cmd::get_netease_playlist_detail,
            recommend_cmd::get_youtube_playlist_detail,
            sync_cmd::get_github_sync_config,
            sync_cmd::get_sync_preferences,
            sync_cmd::validate_github_token,
            sync_cmd::create_github_repo,
            sync_cmd::use_existing_github_repo,
            sync_cmd::configure_github_sync,
            sync_cmd::sync_github,
            sync_cmd::disconnect_github_sync,
            sync_cmd::update_github_sync_settings,
            sync_cmd::update_sync_preferences,
            sync_cmd::update_webdav_sync_settings,
            sync_cmd::clear_app_cache,
            sync_cmd::export_playlists,
            sync_cmd::import_playlists,
            sync_cmd::export_config,
            sync_cmd::import_config,
            sync_cmd::get_webdav_sync_config,
            sync_cmd::configure_webdav_sync,
            community_cmd::mov_legacy_contribution_years,
            community_cmd::mov_withdraw_contribution,
            community_cmd::mov_local_daily_stats,
            community_cmd::mov_open_stats_status,
            community_cmd::mov_open_stats_upload,
            community_cmd::mov_open_stats_mine,
            community_cmd::mov_open_stats_withdraw_all,
            community_cmd::mov_open_stats_summary,
            community_cmd::mov_check_update,
            sync_cmd::mov_cloud_auth,
            sync_cmd::mov_cloud_key,
            sync_cmd::mov_cloud_export_recovery_code,
            sync_cmd::mov_cloud_upgrade_e2ee,
            sync_cmd::mov_handoff_choice,
            sync_cmd::mov_playback,
            sync_cmd::mov_cloud_logout,
            mov_desktop::sync::account_binding::mov_cred_status,
            mov_desktop::sync::account_binding::mov_cred_unlock,
            mov_desktop::sync::account_binding::mov_cred_set_sync_enabled,
            mov_desktop::sync::account_binding::mov_cred_set_provider_enabled,
            mov_desktop::sync::account_binding::mov_cred_set_require_approval,
            mov_desktop::sync::account_binding::mov_cred_sync_now,
            mov_desktop::sync::account_binding::mov_cred_restore,
            mov_desktop::sync::account_binding::mov_cred_delete_provider,
            mov_desktop::sync::account_binding::mov_cred_delete_all,
            mov_desktop::sync::account_binding::mov_cred_request_approval,
            mov_desktop::sync::account_binding::mov_cred_poll_approval,
            mov_desktop::sync::account_binding::mov_cred_approve_device,
            mov_desktop::sync::account_binding::mov_cred_reject_device,
            mov_desktop::sync::account_binding::mov_cred_revoke_device,
            sync_cmd::sync_webdav,
            sync_cmd::disconnect_webdav_sync,
            download_cmd::download_track,
            download_cmd::list_downloads,
            download_cmd::validate_downloads,
            download_cmd::delete_download,
            download_cmd::cancel_download,
            download_cmd::cancel_all_downloads,
            download_cmd::set_download_dir,
            download_cmd::get_default_download_dir,
            download_cmd::reveal_file,
            listen_together_cmd::lt_create_room,
            listen_together_cmd::lt_join_room,
            listen_together_cmd::lt_get_room_state,
            listen_together_cmd::lt_connect_ws,
            listen_together_cmd::lt_disconnect_ws,
            listen_together_cmd::lt_send_event,
            listen_together_cmd::lt_send_ping,
            stats_cmd::record_playback_session,
            stats_cmd::record_playback_sessions,
            stats_cmd::get_playback_stats,
            stats_cmd::get_playback_stats_overview,
            stats_cmd::clear_playback_stats,
            stats_cmd::remove_playback_stats,
            stats_cmd::playback_stats_identity_key,
            debug_cmd::is_perf_enabled,
            debug_cmd::record_perf_event,
            ]);
            move |invoke: tauri::ipc::Invoke<tauri::Wry>| {
                let label = invoke.message.webview().label().to_string();
                if label != "main" {
                    let command = invoke.message.command().to_string();
                    log::warn!(
                        target: "security",
                        "已拦截非主窗口 '{label}' 的 IPC 调用: {command}"
                    );
                    invoke
                        .resolver
                        .reject(format!("IPC not allowed from window '{label}'"));
                    return true;
                }
                app_handler(invoke)
            }
        })
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|app_handle, event| {
            #[cfg(target_os = "macos")]
            macos_native::on_run_event(app_handle, &event);
            #[cfg(target_os = "linux")]
            linux_native::on_run_event(app_handle, &event);

            #[cfg(windows)]
            if let tauri::RunEvent::WindowEvent {
                label,
                event: tauri::WindowEvent::ScaleFactorChanged { scale_factor, .. },
                ..
            } = &event
            {
                if label == "main" {
                    if let Some(win) = app_handle.get_webview_window(label) {
                        taskbar_icon::apply(&win, *scale_factor);
                    }
                }
            }

            // 退出前 flush 一次轮转 Cookie：60s 定时器之外，退出前最后一窗口的
            // Set-Cookie 轮换令牌若不落盘，下次启动会重放旧令牌导致偶发掉登录（AU-05）
            // AppKit's Dock/system Quit can deliver only Exit. The state is still live here.
            #[cfg(target_os = "macos")]
            let should_flush = matches!(event, tauri::RunEvent::Exit);
            #[cfg(not(target_os = "macos"))]
            let should_flush = matches!(event, tauri::RunEvent::ExitRequested { .. });
            if should_flush {
                let state = app_handle.state::<AppState>();
                auth_cmd::persist_rotated_cookies(app_handle, state.inner());
            }
        });
}

#[cfg(test)]
mod tests {
    use super::{classify_playback_finish, PlaybackFinishState};

    #[test]
    fn unknown_duration_eof_ends_track() {
        assert_eq!(
            classify_playback_finish(true, true, 10_000, 0),
            PlaybackFinishState::Ended,
        );
    }

    #[test]
    fn known_duration_near_end_eof_ends_track() {
        assert_eq!(
            classify_playback_finish(true, true, 97_000, 100_000),
            PlaybackFinishState::Ended,
        );
    }

    #[test]
    fn known_duration_middle_eof_is_stalled() {
        assert_eq!(
            classify_playback_finish(true, true, 30_000, 100_000),
            PlaybackFinishState::Stalled,
        );
    }
}
