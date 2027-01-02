// Native Linux desktop integration: cold-launch CLI / .desktop %U file arguments,
// single-instance handoff, and drag-and-drop audio opening.
use crate::open_inbox::{argument_paths, OpenInbox};
use mov_desktop::{
    error::{AppError, AppResult},
    library::scanner::{read_opened_audio_files, ScanResult, ScanSkipped, OPEN_AUDIO_EXTENSIONS},
};
use parking_lot::Mutex;
use std::{
    path::{Path, PathBuf},
    sync::atomic::{AtomicBool, Ordering},
};
use tauri::{AppHandle, DragDropEvent, Emitter, Manager, RunEvent, State, WindowEvent};

const MAIN: &str = "main";

#[derive(Default)]
pub(crate) struct LinuxNativeState {
    inbox: Mutex<OpenInbox>,
    frontend_ready: AtomicBool,
}

fn show_main(app: &AppHandle) {
    if let Some(win) = app.get_webview_window(MAIN) {
        let _ = win.unminimize();
        let _ = win.show();
        let _ = win.set_focus();
    }
}

fn enqueue(app: &AppHandle, paths: impl IntoIterator<Item = PathBuf>) {
    let state = app.state::<LinuxNativeState>();
    let added = state.inbox.lock().extend(paths);
    if added && state.frontend_ready.load(Ordering::Acquire) {
        show_main(app);
        // Never send file paths over a broadcast event; only the guarded main IPC drains them.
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

// The inbox owns all paths; the webview cannot use this IPC to ask for arbitrary files.
#[tauri::command]
pub(crate) async fn linux_take_open_files(
    state: State<'_, LinuxNativeState>,
) -> AppResult<ScanResult> {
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

pub(crate) fn on_run_event(app: &AppHandle, event: &RunEvent) {
    if let RunEvent::WindowEvent {
        label,
        event: WindowEvent::DragDrop(DragDropEvent::Drop { paths, .. }),
        ..
    } = event
    {
        if label == MAIN {
            enqueue(app, paths.iter().cloned());
        }
    }
}
