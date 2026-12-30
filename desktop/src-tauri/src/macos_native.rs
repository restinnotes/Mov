// Native macOS shell only. Keep a single live main webview (player + queue);
// closing a temporary login window must still close that window normally.
use crate::open_inbox::{argument_paths, OpenInbox};
use mov_desktop::{
    error::{AppError, AppResult},
    library::scanner::{read_opened_audio_files, ScanResult, ScanSkipped, OPEN_AUDIO_EXTENSIONS},
};
use parking_lot::Mutex;
use std::{
    path::{Path, PathBuf},
    sync::atomic::{AtomicBool, Ordering},
    time::Duration,
};
use tauri::{
    menu::{
        AboutMetadata, Menu, MenuEvent, MenuItem, PredefinedMenuItem as Role, Submenu,
        HELP_SUBMENU_ID, WINDOW_SUBMENU_ID,
    },
    AppHandle, DragDropEvent, Emitter, Manager, RunEvent, State, WindowEvent, Wry,
};
use tauri_plugin_dialog::DialogExt;

const MAIN: &str = "main";

#[derive(Default)]
pub(crate) struct NativeState {
    inbox: Mutex<OpenInbox>,
    frontend_ready: AtomicBool,
    quit_waiting: AtomicBool,
}

pub(crate) fn menu(app: &AppHandle) -> tauri::Result<Menu<Wry>> {
    let item =
        |id: &str, label: &str, key: Option<&str>| MenuItem::with_id(app, id, label, true, key);
    let about = AboutMetadata {
        name: Some("Mov.".into()),
        version: Some(env!("BUILD_VERSION").into()),
        ..Default::default()
    };
    // Use AppKit responder-chain roles for editing, hide, close, zoom and fullscreen;
    // never translate Cmd+C/V/Z into WebView key events, especially in a login window.
    Menu::with_items(
        app,
        &[
            &Submenu::with_items(
                app,
                "Mov.",
                true,
                &[
                    &Role::about(app, Some("About Mov."), Some(about))?,
                    &Role::separator(app)?,
                    &item("mov-settings", "Settings…", Some("Cmd+Comma"))?,
                    &Role::separator(app)?,
                    &Role::services(app, None)?,
                    &Role::separator(app)?,
                    &Role::hide(app, Some("Hide Mov."))?,
                    &Role::hide_others(app, None)?,
                    &Role::show_all(app, None)?,
                    &Role::separator(app)?,
                    // Custom Quit invokes the same frontend persistence as the other desktops,
                    // without turning the red close button into Quit. Never hang on a dead page.
                    &item("mov-quit", "Quit Mov.", Some("Cmd+Q"))?,
                ],
            )?,
            &Submenu::with_items(
                app,
                "File",
                true,
                &[
                    &item("mov-open", "Open Audio Files…", Some("Cmd+O"))?,
                    &Role::close_window(app, None)?,
                ],
            )?,
            &Submenu::with_items(
                app,
                "Edit",
                true,
                &[
                    &Role::undo(app, None)?,
                    &Role::redo(app, None)?,
                    &Role::separator(app)?,
                    &Role::cut(app, None)?,
                    &Role::copy(app, None)?,
                    &Role::paste(app, None)?,
                    &Role::select_all(app, None)?,
                ],
            )?,
            &Submenu::with_items(app, "View", true, &[&Role::fullscreen(app, None)?])?,
            // Web shortcuts (Space, Cmd+arrows) must still yield to active editors.
            // Don't install the same accelerators in the global application menu.
            &Submenu::with_items(
                app,
                "Playback",
                true,
                &[
                    &item("mov-toggle", "Play/Pause", None)?,
                    &item("mov-next", "Next Track", None)?,
                    &item("mov-previous", "Previous Track", None)?,
                ],
            )?,
            &Submenu::with_id_and_items(
                app,
                WINDOW_SUBMENU_ID,
                "Window",
                true,
                &[
                    &Role::minimize(app, None)?,
                    &Role::maximize(app, None)?,
                    &Role::separator(app)?,
                    &item("mov-show", "Show Mov.", None)?,
                ],
            )?,
            &Submenu::with_id_and_items(
                app,
                HELP_SUBMENU_ID,
                "Help",
                true,
                &[&item("mov-help", "Mov. Help", None)?],
            )?,
        ],
    )
}

fn show_main(app: &AppHandle) {
    if let Some(win) = app.get_webview_window(MAIN) {
        let _ = app.show(); // Cmd+H hides the application, not just the window.
        let _ = win.unminimize();
        let _ = win.show();
        let _ = win.set_focus();
    }
}

fn enqueue(app: &AppHandle, paths: impl IntoIterator<Item = PathBuf>) {
    let state = app.state::<NativeState>();
    let added = state.inbox.lock().extend(paths);
    if added && state.frontend_ready.load(Ordering::Acquire) {
        show_main(app);
        // No paths/metadata on a broadcast channel. Only the guarded main IPC can drain.
        let _ = app.emit_to(MAIN, "native:open-files", ());
    }
}

pub(crate) fn initial_arguments(app: &AppHandle) {
    if let Ok(cwd) = std::env::current_dir() {
        enqueue(
            app,
            argument_paths(std::env::args_os(), &cwd, OPEN_AUDIO_EXTENSIONS),
        );
    }
}

pub(crate) fn second_instance(app: &AppHandle, args: Vec<String>, cwd: &str) {
    enqueue(
        app,
        argument_paths(args, Path::new(cwd), OPEN_AUDIO_EXTENSIONS),
    );
    show_main(app);
}

// The inbox owns all paths. The webview cannot use this IPC to ask for arbitrary files.
#[tauri::command]
pub(crate) async fn macos_take_open_files(state: State<'_, NativeState>) -> AppResult<ScanResult> {
    state.frontend_ready.store(true, Ordering::Release);
    let (paths, omitted) = state.inbox.lock().take();
    if paths.is_empty() {
        return Ok(ScanResult {
            tracks: vec![],
            skipped: vec![],
        });
    }
    tokio::task::spawn_blocking(move || {
        let mut result = read_opened_audio_files(paths);
        if omitted > 0 {
            result.skipped.push(ScanSkipped {
                path: String::new(),
                reason: format!("一次打开的文件过多，另有 {omitted} 个文件未打开"),
            });
        }
        result
    })
    .await
    .map_err(|err| AppError::Other(format!("无法读取所选音频: {err}")))
}

fn open_dialog(app: &AppHandle) {
    show_main(app);
    let Some(win) = app.get_webview_window(MAIN) else {
        return;
    };
    let handle = app.clone();
    app.dialog()
        .file()
        .set_parent(&win)
        .add_filter("Audio", OPEN_AUDIO_EXTENSIONS)
        .pick_files(move |files| {
            if let Some(files) = files {
                enqueue(
                    &handle,
                    files.into_iter().filter_map(|f| f.into_path().ok()),
                );
            }
        });
}

fn complete_quit(app: &AppHandle) {
    // Only complete a native-requested quit, and allow at most one exit (ack vs timer).
    if app
        .state::<NativeState>()
        .quit_waiting
        .swap(false, Ordering::AcqRel)
    {
        app.exit(0);
    }
}

#[tauri::command]
pub(crate) fn macos_complete_quit(app: AppHandle) {
    complete_quit(&app);
}

fn request_quit(app: &AppHandle) {
    if app
        .state::<NativeState>()
        .quit_waiting
        .swap(true, Ordering::AcqRel)
    {
        return;
    }
    let _ = app.emit_to(MAIN, "native:quit-requested", ());
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(Duration::from_secs(3)).await;
        complete_quit(&app);
    });
}

pub(crate) fn on_menu_event(app: &AppHandle, event: MenuEvent) {
    let event_name = match event.id().as_ref() {
        "mov-open" => return open_dialog(app),
        "mov-show" => return show_main(app),
        "mov-quit" => return request_quit(app),
        "mov-settings" => {
            show_main(app);
            "native:settings"
        }
        "mov-help" => {
            show_main(app);
            "native:help"
        }
        "mov-toggle" => "media:toggle",
        "mov-next" => "media:next",
        "mov-previous" => "media:previous",
        _ => return,
    };
    let _ = app.emit_to(MAIN, event_name, ());
}

pub(crate) fn on_run_event(app: &AppHandle, event: &RunEvent) {
    match event {
        RunEvent::Opened { urls } => {
            // LaunchServices may send file URLs with percent-encoded Unicode or spaces.
            // Reject network URLs (including nonlocal authorities); don't treat them as paths.
            enqueue(
                app,
                urls.iter()
                    .filter(|u| u.scheme() == "file")
                    .filter_map(|u| u.to_file_path().ok()),
            );
        }
        RunEvent::Reopen {
            has_visible_windows,
            ..
        } => {
            if !has_visible_windows
                || app.get_webview_window(MAIN).is_some_and(|w| {
                    !w.is_visible().unwrap_or(true) || w.is_minimized().unwrap_or(false)
                })
            {
                show_main(app);
            }
        }
        RunEvent::WindowEvent { label, event, .. } if label == MAIN => match event {
            WindowEvent::CloseRequested { api, .. } => {
                if let Some(win) = app.get_webview_window(MAIN) {
                    api.prevent_close();
                    let _ = win.hide();
                }
            }
            WindowEvent::DragDrop(DragDropEvent::Drop { paths, .. }) => {
                enqueue(app, paths.iter().cloned());
            }
            _ => {}
        },
        _ => {}
    }
}
