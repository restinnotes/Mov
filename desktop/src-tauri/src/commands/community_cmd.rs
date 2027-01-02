use crate::error::{AppError, AppResult};
use crate::state::AppState;
use crate::stats::{daily_shard_key, StatsStore};
#[cfg(test)]
use crate::stats::StatsPeriod;
use crate::sync::{manager, mov};
use chrono::{Datelike, Local, TimeZone};
use serde_json::{json, Value};
use std::collections::BTreeMap;
use tauri::{AppHandle, State};

const OPEN_STATS_SECRET_KEY: &str = "open-stats-token";
const OPEN_STATS_MAX_DAYS_PER_BATCH: usize = 31;

const UPDATE_ORIGINS: [&str; 2] = [
    "https://mov.restinnotes.me/",
    "https://mov-download.pages.dev/",
];

async fn race_update_origins(
    client: reqwest::Client,
    timeout: std::time::Duration,
) -> Result<(&'static str, Value), AppError> {
    let mut set = tokio::task::JoinSet::new();
    for origin in UPDATE_ORIGINS {
        let http = client.clone();
        set.spawn(async move {
            let url = format!("{origin}update.json");
            let resp = http
                .get(&url)
                .timeout(timeout)
                .send()
                .await
                .and_then(|r| r.error_for_status())
                .map_err(AppError::from)?;
            let val = resp.json::<Value>().await.map_err(AppError::from)?;
            Ok::<(&'static str, Value), AppError>((origin, val))
        });
    }
    let mut last_err = None;
    while let Some(joined) = set.join_next().await {
        match joined {
            Ok(Ok(hit)) => {
                set.abort_all();
                return Ok(hit);
            }
            Ok(Err(e)) => last_err = Some(e),
            Err(e) => last_err = Some(AppError::Other(e.to_string())),
        }
    }
    Err(last_err.unwrap_or_else(|| AppError::Other("update check failed".into())))
}

#[tauri::command]
pub async fn mov_check_update(state: State<'_, AppState>) -> AppResult<Value> {
    let timeout = std::time::Duration::from_secs(6);
    let (site_url, manifest) = match race_update_origins(state.http(), timeout).await {
        Ok(hit) => hit,
        Err(primary_err) => race_update_origins(state.alt_http(), timeout)
            .await
            .map_err(|_| primary_err)?,
    };
    let built = chrono::NaiveDateTime::parse_from_str(env!("BUILD_TIMESTAMP"), "%Y-%m-%d %H:%M:%S UTC")
        .map_err(|_| {
            AppError::Other(
                crate::i18n::msg("无法读取本地构建日期", "Unable to read local build date.").into(),
            )
        })? + chrono::Duration::hours(8);
    let mut res = platform_update(
        &manifest,
        std::env::consts::OS,
        built.format("%Y%m%d%H%M").to_string(),
    );
    if let Some(obj) = res.as_object_mut() {
        obj.insert("siteUrl".to_string(), json!(site_url));
    }
    Ok(res)
}

// An unpublished platform is not up to date and must never inherit an unrelated installer.
fn platform_update(manifest: &Value, platform: &str, current: String) -> Value {
    json!({"current": current, "platform": platform, "latest": manifest.get(platform)})
}

// Collect ONLY this device's daily counters so cloud-synced devices never double-count.
fn local_daily_stats(store: &StatsStore, device: &str, days: u32, now_ms: i64) -> Vec<Value> {
    let clamped_days = days.clamp(1, 400) as i64;
    let today = Local
        .timestamp_millis_opt(now_ms)
        .single()
        .map(|dt| dt.date_naive())
        .unwrap_or_else(|| Local::now().date_naive());
    let earliest = today - chrono::Duration::days(clamped_days - 1);
    let mut grouped: BTreeMap<String, Vec<Value>> = BTreeMap::new();

    for b in &store.buckets {
        let Some(moment) = Local.timestamp_millis_opt(b.day_start_at).single() else {
            continue;
        };
        let date = moment.date_naive();
        if date < earliest || date > today {
            continue;
        }
        let mut listen_ms = 0_i64;
        let mut play_count = 0_i32;
        if let Some(shards) = store
            .daily_shards
            .get(&daily_shard_key(b.day_start_at, &b.identity_key))
        {
            for s in shards.iter().filter(|s| s.device_id == device) {
                listen_ms = listen_ms.saturating_add(s.total_listen_ms.max(0));
                play_count = play_count.saturating_add(s.play_count.max(0));
            }
        }
        if listen_ms < 1000 {
            continue;
        }
        let day_key = date.format("%Y-%m-%d").to_string();
        grouped.entry(day_key).or_default().push(json!({
            "identityKey": b.identity_key,
            "id": b.id,
            "name": b.name,
            "artist": b.artist,
            "album": b.album,
            "albumId": b.album_id,
            "coverUrl": b.cover_url,
            "mediaUri": b.media_uri,
            "durationMs": b.duration_ms,
            "totalListenMs": listen_ms,
            "playCount": play_count,
            "lastPlayedAt": b.last_played_at,
            "firstPlayedAt": b.first_played_at,
        }));
    }

    grouped
        .into_iter()
        .map(|(day, items)| json!({ "day": day, "items": items }))
        .collect()
}

#[tauri::command]
pub async fn mov_local_daily_stats(
    app: AppHandle,
    state: State<'_, AppState>,
    days: Option<u32>,
) -> AppResult<Vec<Value>> {
    let device_id = manager::get_or_create_device_id_pub(&app);
    let now_ms = chrono::Utc::now().timestamp_millis();
    let store = state.stats.lock();
    Ok(local_daily_stats(&store, &device_id, days.unwrap_or(30), now_ms))
}

#[tauri::command]
pub async fn mov_open_stats_status() -> AppResult<Value> {
    let has_token = mov::read_secret(OPEN_STATS_SECRET_KEY)?.is_some();
    Ok(json!({ "hasToken": has_token }))
}

fn ensure_open_stats_token() -> AppResult<String> {
    if let Some(existing) = mov::read_secret(OPEN_STATS_SECRET_KEY)? {
        if existing.len() == 64 && existing.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Ok(existing);
        }
    }
    let token = mov::random_code();
    mov::write_secret(OPEN_STATS_SECRET_KEY, &token)?;
    Ok(token)
}

#[tauri::command]
pub async fn mov_open_stats_upload(
    state: State<'_, AppState>,
    days: Vec<Value>,
) -> AppResult<Value> {
    if days.is_empty() {
        return Ok(json!({ "ok": true, "acceptedDays": 0, "deletedDays": 0 }));
    }
    let token = ensure_open_stats_token()?;
    let mut accepted_days = 0_u64;
    let mut deleted_days = 0_u64;
    let mut updated_at = 0_u64;
    let http = state.http();
    let url = format!("{}/v1/open-stats/daily", mov::ORIGIN);
    for chunk in days.chunks(OPEN_STATS_MAX_DAYS_PER_BATCH) {
        let body = json!({ "days": chunk });
        let resp: Value = mov::send_with_fallback(&url, |target| {
            http.put(target)
                .bearer_auth(&token)
                .json(&body)
                .timeout(std::time::Duration::from_secs(15))
        })
        .await?
        .error_for_status()?
        .json()
        .await?;
        accepted_days += resp["acceptedDays"].as_u64().unwrap_or(0);
        deleted_days += resp["deletedDays"].as_u64().unwrap_or(0);
        if let Some(ts) = resp["updatedAt"].as_u64() {
            updated_at = updated_at.max(ts);
        }
    }
    Ok(json!({
        "ok": true,
        "acceptedDays": accepted_days,
        "deletedDays": deleted_days,
        "updatedAt": updated_at,
    }))
}

#[tauri::command]
pub async fn mov_open_stats_mine(state: State<'_, AppState>) -> AppResult<Value> {
    let Some(token) = mov::read_secret(OPEN_STATS_SECRET_KEY)? else {
        return Ok(json!({
            "totalDays": 0,
            "totalListenMs": 0,
            "totalPlays": 0,
            "days": []
        }));
    };
    let http = state.http();
    let url = format!("{}/v1/open-stats/mine", mov::ORIGIN);
    let resp: Value = mov::send_with_fallback(&url, |target| {
        http.get(target)
            .bearer_auth(&token)
            .timeout(std::time::Duration::from_secs(12))
    })
    .await?
    .error_for_status()?
    .json()
    .await?;
    Ok(resp)
}

#[tauri::command]
pub async fn mov_open_stats_withdraw_all(state: State<'_, AppState>) -> AppResult<Value> {
    let Some(token) = mov::read_secret(OPEN_STATS_SECRET_KEY)? else {
        return Ok(json!({ "ok": true, "deletedDays": 0 }));
    };
    let http = state.http();
    let url = format!("{}/v1/open-stats", mov::ORIGIN);
    let resp: Value = mov::send_with_fallback(&url, |target| {
        http.delete(target)
            .bearer_auth(&token)
            .timeout(std::time::Duration::from_secs(12))
    })
    .await?
    .error_for_status()?
    .json()
    .await?;
    mov::forget_secret(OPEN_STATS_SECRET_KEY)?;
    Ok(resp)
}

#[tauri::command]
pub async fn mov_open_stats_summary(
    state: State<'_, AppState>,
    period: Option<String>,
) -> AppResult<Value> {
    let p = match period.as_deref() {
        Some("week") => "week",
        Some("year") => "year",
        _ => "month",
    };
    let http = state.http();
    let url = format!("{}/v1/open-stats/summary?period={p}", mov::ORIGIN);
    let resp: Value = mov::send_with_fallback(&url, |target| {
        http.get(target).timeout(std::time::Duration::from_secs(12))
    })
    .await?
    .error_for_status()?
    .json()
    .await?;
    Ok(resp)
}

// Only this device's daily counters count towards its community contribution.
#[cfg(test)]
fn annual(store: &StatsStore, device: &str, year: i32) -> Value {
    let mut days = std::collections::HashSet::new();
    let mut local = StatsStore::default();
    for b in &store.buckets {
        let Some(day) = Local.timestamp_millis_opt(b.day_start_at).single() else { continue };
        if day.year() != year { continue }
        let mut row = b.clone();
        row.total_listen_ms = 0;
        row.play_count = 0;
        if let Some(shards) = store.daily_shards.get(&daily_shard_key(b.day_start_at, &b.identity_key)) {
            for s in shards.iter().filter(|s| s.device_id == device) {
                row.total_listen_ms += s.total_listen_ms.max(0);
                row.play_count += s.play_count.max(0);
            }
        }
        if row.total_listen_ms <= 0 { continue }
        days.insert(day.ordinal());
        local.buckets.push(row);
    }
    let start = Local.with_ymd_and_hms(year, 1, 1, 12, 0, 0).earliest().unwrap_or_else(Local::now);
    let summary = local.summarize(StatsPeriod::Year, start.timestamp_millis());
    let items: Vec<_> = summary.items.iter().map(|item| {
        let mut value = json!(item);
        value["id"] = json!(item.id);
        value
    }).collect();
    json!({"year":year, "days":days.len(), "items":items, "totalListenMs":summary.total_listen_ms})
}

// Older clients stored a per-year credential independently of sync login.
#[tauri::command]
pub async fn mov_legacy_contribution_years() -> AppResult<Vec<i32>> {
    let mut years = Vec::new();
    for year in (2025..=Local::now().year()).rev() {
        if mov::read_secret(&format!("community-{year}"))?.is_some() {
            years.push(year);
        }
    }
    Ok(years)
}

#[tauri::command]
pub async fn mov_withdraw_contribution(state: State<'_, AppState>, year: i32) -> AppResult<()> {
    if !(2025..=Local::now().year()).contains(&year) {
        return Err(AppError::Other(
            crate::i18n::msg("年份无效", "Invalid year.").into(),
        ));
    }
    let key = format!("community-{year}");
    let token = mov::read_secret(&key)?.ok_or_else(|| {
        AppError::Other(
            crate::i18n::msg(
                "这台设备没有该年的提交凭据",
                "This device has no submission token for that year.",
            )
            .into(),
        )
    })?;
    let http = state.http();
    let url = format!("{}/v1/community/{year}", mov::ORIGIN);
    mov::send_with_fallback(&url, |target| {
        http.delete(target)
            .bearer_auth(&token)
            .timeout(std::time::Duration::from_secs(10))
    })
    .await?
    .error_for_status()?;
    mov::forget_secret(&key)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn updates_are_selected_only_for_the_running_platform() {
        let mut manifest = json!({"windows": {"build": 202612271411_u64}, "android": {"build": 202612271403_u64}});
        let current = "202612251000";
        assert!(platform_update(&manifest, "macos", current.into())["latest"].is_null());
        assert!(platform_update(&manifest, "linux", current.into())["latest"].is_null());
        manifest["macos"] = json!({"build": 202612281200_u64});
        let mac = platform_update(&manifest, "macos", current.into());
        assert_eq!(mac["latest"], manifest["macos"]);
        assert_eq!(mac["platform"], "macos");
        assert_eq!(mac["current"], current);
        assert_eq!(platform_update(&manifest, "windows", current.into())["latest"], manifest["windows"]);
    }

    #[test]
    fn update_origins_prefer_custom_domain_before_pages_fallback() {
        assert_eq!(UPDATE_ORIGINS[0], "https://mov.restinnotes.me/");
        assert_eq!(UPDATE_ORIGINS[1], "https://mov-download.pages.dev/");
    }

    #[test]
    fn annual_is_per_calendar_year_and_local_device() {
        let mut store = StatsStore::default();
        let s = crate::stats::PlaybackSession { identity_key:"a".into(), listened_ms:65000, ..Default::default() };
        for (day,device) in [((2024,1,1),"one"),((2024,12,31),"one"),((2025,1,1),"one"),((2025,1,1),"other")] {
            store.record(&s, device, Local.with_ymd_and_hms(day.0,day.1,day.2,12,0,0).unwrap().timestamp_millis());
        }
        assert_eq!(annual(&store,"one",2024)["days"],2);
        assert_eq!(annual(&store,"one",2025)["totalListenMs"],65000);
    }

    #[test]
    fn local_daily_stats_filters_device_window_and_min_duration() {
        let mut store = StatsStore::default();
        let now = Local.with_ymd_and_hms(2026, 12, 27, 12, 0, 0).unwrap().timestamp_millis();
        let yesterday = Local.with_ymd_and_hms(2026, 12, 26, 12, 0, 0).unwrap().timestamp_millis();
        let old = Local.with_ymd_and_hms(2026, 11, 1, 12, 0, 0).unwrap().timestamp_millis();
        let s_ok = crate::stats::PlaybackSession {
            identity_key: "a".into(),
            listened_ms: 65_000,
            play_count_increment: 1,
            ..Default::default()
        };
        let s_short = crate::stats::PlaybackSession {
            identity_key: "b".into(),
            listened_ms: 500,
            play_count_increment: 0,
            ..Default::default()
        };
        store.record(&s_ok, "mine", now);
        store.record(&s_ok, "other", now);
        store.record(&s_short, "mine", now);
        store.record(&s_ok, "mine", yesterday);
        store.record(&s_ok, "mine", old);

        let days = local_daily_stats(&store, "mine", 7, now);
        assert_eq!(days.len(), 2);
        assert_eq!(days[0]["day"], "2026-12-26");
        assert_eq!(days[1]["day"], "2026-12-27");
        let items = days[1]["items"].as_array().unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0]["totalListenMs"], 65_000);
        assert_eq!(items[0]["playCount"], 1);
    }
}
