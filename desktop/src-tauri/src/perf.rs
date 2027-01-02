//! 零轮询、默认关闭的桌面端 P0/P1 性能与稳定性诊断落盘模块
//!
//! 开关方式：创建 `<data_dir>/Mov/.perf-enabled` 文件或设置环境变量 `MOV_PERF=1`
//! （可通过 `tools/windows-perf-baseline.ps1 -Action enable/disable` 一键开关）。
//! 默认未开启时零磁盘写入、零后台线程、零轮询开销。

use std::fs::OpenOptions;
use std::io::Write;
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};

use serde_json::{json, Value};

static FILE_LOCK: Mutex<()> = Mutex::new(());
static ENV_ENABLED: OnceLock<bool> = OnceLock::new();

pub fn perf_dir() -> PathBuf {
    let mut path = dirs_next::data_dir().unwrap_or_else(|| PathBuf::from("."));
    path.push("Mov");
    path
}

pub fn perf_flag_path() -> PathBuf {
    perf_dir().join(".perf-enabled")
}

pub fn perf_events_path() -> PathBuf {
    perf_dir().join("perf-events.jsonl")
}

pub fn is_enabled() -> bool {
    let by_env = *ENV_ENABLED.get_or_init(|| {
        std::env::var("MOV_PERF")
            .map(|v| matches!(v.trim(), "1" | "true" | "TRUE" | "yes" | "on"))
            .unwrap_or(false)
    });
    if by_env {
        return true;
    }
    perf_flag_path().exists()
}

pub fn emit(event: &str, fields: Value) {
    if !is_enabled() {
        return;
    }
    let record = json!({
        "ts": chrono::Utc::now().timestamp_millis(),
        "event": event,
        "fields": fields,
    });
    let Ok(line) = serde_json::to_string(&record) else {
        return;
    };
    let Ok(_guard) = FILE_LOCK.lock() else {
        return;
    };
    let dir = perf_dir();
    if std::fs::create_dir_all(&dir).is_err() {
        return;
    }
    if let Ok(mut file) = OpenOptions::new()
        .create(true)
        .append(true)
        .open(perf_events_path())
    {
        let _ = writeln!(file, "{line}");
    }
}
