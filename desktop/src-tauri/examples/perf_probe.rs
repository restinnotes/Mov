//! 隔离无窗口 Windows P0/P1 核心链路实测探针（不弹窗、不抢焦点、不碰主窗口）
//!
//! 直接调用生产库 `mov_desktop` 的真实搜索、URL 解析、渐进远程流打开、Symphonia 首帧解码与 Seek，
//! 按 P0/P1 标准输出每段耗时、P50/P95/Max、首次成功率与回退率。
//!
//! 用法：cargo run --release --example perf_probe -- before-v1

use std::sync::atomic::AtomicU64;
use std::sync::Arc;
use std::time::{Duration, Instant};

use mov_desktop::api::youtube::playback::resolve_audio_streams;
use mov_desktop::audio::pcm::PcmSource;
use mov_desktop::audio::remote::{RemoteAudioSource, SymphoniaAudioDecoder};
use mov_desktop::state::AppState;

fn percentile(vals: &[u64], pct: f64) -> u64 {
    if vals.is_empty() {
        return 0;
    }
    let mut s = vals.to_vec();
    s.sort_unstable();
    if s.len() == 1 {
        return s[0];
    }
    let idx = (pct / 100.0) * ((s.len() - 1) as f64);
    let lo = idx.floor() as usize;
    let hi = idx.ceil() as usize;
    if lo == hi {
        return s[lo];
    }
    let frac = idx - (lo as f64);
    ((s[lo] as f64) * (1.0 - frac) + (s[hi] as f64) * frac).round() as u64
}

fn fmt_stats(vals: &[u64], slow_ms: u64) -> String {
    if vals.is_empty() {
        return "无成功样本".to_string();
    }
    let p50 = percentile(vals, 50.0);
    let p95 = percentile(vals, 95.0);
    let max = *vals.iter().max().unwrap_or(&0);
    let slow = vals.iter().filter(|&&v| v > slow_ms).count();
    format!(
        "P50={}ms / P95={}ms / Max={}ms (>{}ms: {}/{})",
        p50,
        p95,
        max,
        slow_ms,
        slow,
        vals.len()
    )
}

fn referer_for(url: &str) -> String {
    if url.contains("bilivideo.") || url.contains("akamaized.") || url.contains("bilibili.com") {
        "https://www.bilibili.com/".to_string()
    } else if url.contains("music.126.net") {
        "https://music.163.com/".to_string()
    } else {
        String::new()
    }
}

async fn probe_stream_and_seek(
    state: &AppState,
    url: &str,
    duration_hint_ms: u64,
    gen_counter: &Arc<AtomicU64>,
) -> Result<(u64, u64, Option<u64>), String> {
    let gen = gen_counter.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1;
    let open_start = Instant::now();
    let remote = RemoteAudioSource::open(
        state.http(),
        url.to_string(),
        referer_for(url),
        None,
        duration_hint_ms,
        Arc::clone(gen_counter),
        gen,
    )
    .await
    .map_err(|e| format!("open: {e}"))?;
    let open_ms = open_start.elapsed().as_millis() as u64;

    let decode_start = Instant::now();
    let (decode_ms, seek_ms) = tokio::task::spawn_blocking(move || -> Result<(u64, Option<u64>), String> {
        let mut decoder = SymphoniaAudioDecoder::new_remote(remote)
            .map_err(|e| format!("decoder_new: {e}"))?;
        let first = decoder.next();
        if first.is_none() {
            return Err("empty first pcm sample".to_string());
        }
        let d_ms = decode_start.elapsed().as_millis() as u64;

        let target_ms = if duration_hint_ms > 40_000 {
            duration_hint_ms / 3
        } else {
            10_000
        };
        let seek_start = Instant::now();
        let s_ms = match decoder.try_seek(Duration::from_millis(target_ms)) {
            Ok(()) => {
                let _ = decoder.next();
                Some(seek_start.elapsed().as_millis() as u64)
            }
            Err(_) => None,
        };
        Ok((d_ms, s_ms))
    })
    .await
    .map_err(|e| format!("join: {e}"))??;

    Ok((open_ms, decode_ms, seek_ms))
}

#[tokio::main]
async fn main() {
    let label = std::env::args().nth(1).unwrap_or_else(|| "probe".to_string());
    let state = AppState::new();
    let gen_counter = Arc::new(AtomicU64::new(0));

    println!("=== Mov. Windows 隔离 CLI P0/P1 实测探针 [{label}] ===");

    // 1. Bilibili 搜索（测单次主词 + 模拟古典 3 词串行+260ms 对比）
    let bili_queries = [
        ("巴赫 BWV 582", vec!["巴赫 BWV 582", "Bach BWV 582", "帕萨卡利亚 巴赫"]),
        ("马勒第五交响曲", vec!["马勒第五交响曲", "Mahler Symphony 5", "马勒 5"]),
        ("贝多芬第九交响曲", vec!["贝多芬第九交响曲", "Beethoven Symphony 9", "贝九"]),
        ("肖邦叙事曲", vec!["肖邦叙事曲", "Chopin Ballade", "肖邦 第一叙事曲"]),
    ];
    let mut bili_first_ms = Vec::new();
    let mut bili_serial3_ms = Vec::new();
    let mut bili_ok = 0usize;
    let mut bili_bvids: Vec<(String, u64)> = Vec::new();

    println!("\n[1/5] Bilibili 搜索 (4 组古典查询)...");
    for (name, variants) in &bili_queries {
        let t0 = Instant::now();
        match state.bilibili().search(variants[0], 1).await {
            Ok(val) => {
                let first_ms = t0.elapsed().as_millis() as u64;
                bili_first_ms.push(first_ms);
                bili_ok += 1;
                if let Some(arr) = val["data"]["result"].as_array() {
                    for item in arr {
                        if let Some(bvid) = item["bvid"].as_str() {
                            if !bvid.is_empty() && !bili_bvids.iter().any(|(b, _)| b == bvid) {
                                bili_bvids.push((bvid.to_string(), 300_000));
                                break;
                            }
                        }
                    }
                }
                // 跑剩余 2 条扩展词（复现当前 search.ts 260ms 错峰串行）
                for extra in variants.iter().skip(1) {
                    tokio::time::sleep(Duration::from_millis(260)).await;
                    if state.bilibili().search(extra, 1).await.is_err() {
                        break;
                    }
                }
                let full_ms = t0.elapsed().as_millis() as u64;
                bili_serial3_ms.push(full_ms);
                println!("  bili '{name}': primary={first_ms}ms, serial3_full={full_ms}ms");
            }
            Err(e) => {
                println!("  bili '{name}': FAILED ({e})");
            }
        }
    }

    // 2. NetEase 搜索
    let ne_queries = ["bach bwv 582", "mahler 5", "beethoven 9", "chopin ballade"];
    let mut ne_ms = Vec::new();
    let mut ne_ok = 0usize;
    let mut ne_ids: Vec<(u64, u64)> = Vec::new();
    println!("\n[2/5] NetEase 搜索 (4 组)...");
    for q in &ne_queries {
        let t0 = Instant::now();
        match state.netease().search(q, 30, 0).await {
            Ok(list) => {
                let dt = t0.elapsed().as_millis() as u64;
                ne_ms.push(dt);
                ne_ok += 1;
                for song in &list {
                    // 优先挑非 VIP 曲目测试真实流
                    if song.fee.unwrap_or(0) != 1 && !ne_ids.iter().any(|(id, _)| *id == song.id) {
                        ne_ids.push((song.id, song.duration_ms));
                        break;
                    }
                }
                println!("  netease '{q}': {dt}ms (items={})", list.len());
            }
            Err(e) => println!("  netease '{q}': FAILED ({e})"),
        }
    }

    // 3. YouTube search_all (现网逻辑：web 2页 + music 并发)
    let yt_queries = ["Bach BWV 582", "Mahler Symphony 5", "Beethoven Symphony 9 Furtwangler"];
    let mut yt_ms = Vec::new();
    let mut yt_ok = 0usize;
    let mut yt_ids: Vec<(String, u64)> = Vec::new();
    println!("\n[3/5] YouTube search_all (3 组)...");
    for q in &yt_queries {
        let t0 = Instant::now();
        match state.youtube().search_all(q, 30).await {
            Ok(list) => {
                let dt = t0.elapsed().as_millis() as u64;
                yt_ms.push(dt);
                yt_ok += 1;
                for item in &list {
                    if !item.video_id.is_empty() && !yt_ids.iter().any(|(id, _)| id == &item.video_id) {
                        yt_ids.push((item.video_id.clone(), item.duration_ms.max(180_000)));
                        break;
                    }
                }
                println!("  youtube '{q}': {dt}ms (items={})", list.len());
            }
            Err(e) => println!("  youtube '{q}': FAILED ({e})"),
        }
    }

    // 4. Bilibili 点歌起播全链路：get_video_pages (点击前RTT) + get_audio_url + RemoteAudioSource + 首帧 + Seek
    println!("\n[4/5] Bilibili 端到端点击→出声 + Seek (最多 3 首)...");
    let mut bili_pages_ms = Vec::new();
    let mut bili_resolve_ms = Vec::new();
    let mut bili_open_ms = Vec::new();
    let mut bili_total_ms = Vec::new();
    let mut bili_seek_ms = Vec::new();
    let mut bili_play_ok = 0usize;
    let mut bili_play_attempts = 0usize;

    for (bvid, dur_hint) in bili_bvids.iter().take(3) {
        bili_play_attempts += 1;
        let t_click = Instant::now();
        let pages = match state.bilibili().get_parsed_video_pages(bvid).await {
            Ok(v) => v,
            Err(e) => {
                println!("  bili {bvid}: pages FAILED ({e})");
                continue;
            }
        };
        let p_ms = t_click.elapsed().as_millis() as u64;
        let cid = pages.first().map(|p| p.cid).unwrap_or(0);
        if cid == 0 {
            println!("  bili {bvid}: no cid");
            continue;
        }
        let t_res = Instant::now();
        let streams = match state.bilibili().get_audio_url(bvid, cid).await {
            Ok(s) if !s.is_empty() => s,
            Ok(_) => {
                println!("  bili {bvid}: empty audio streams");
                continue;
            }
            Err(e) => {
                println!("  bili {bvid}: audio_url FAILED ({e})");
                continue;
            }
        };
        let r_ms = t_res.elapsed().as_millis() as u64;
        match probe_stream_and_seek(&state, &streams[0].url, *dur_hint, &gen_counter).await {
            Ok((o_ms, d_ms, s_ms)) => {
                let total = p_ms + r_ms + o_ms + d_ms;
                bili_play_ok += 1;
                bili_pages_ms.push(p_ms);
                bili_resolve_ms.push(r_ms);
                bili_open_ms.push(o_ms + d_ms);
                bili_total_ms.push(total);
                if let Some(sm) = s_ms {
                    bili_seek_ms.push(sm);
                }
                println!(
                    "  bili {bvid}: click_to_pcm={total}ms (pages={p_ms}ms, playurl={r_ms}ms, open={o_ms}ms, first_pcm={d_ms}ms, seek={s_ms:?}ms)"
                );
            }
            Err(e) => println!("  bili {bvid}: stream FAILED ({e})"),
        }
    }

    // 5. YouTube 点歌起播全链路：resolve_audio_streams (冷/热 visitorData) + RemoteAudioSource + 首帧 + Seek
    println!("\n[5/5] YouTube 端到端点击→出声 + Seek (最多 3 首)...");
    let mut yt_resolve_ms = Vec::new();
    let mut yt_open_ms = Vec::new();
    let mut yt_total_ms = Vec::new();
    let mut yt_seek_ms = Vec::new();
    let mut yt_play_ok = 0usize;
    let mut yt_play_attempts = 0usize;

    for (vid, dur_hint) in yt_ids.iter().take(3) {
        yt_play_attempts += 1;
        let t_click = Instant::now();
        let streams = match resolve_audio_streams(vid, None).await {
            Ok(s) if !s.is_empty() => s,
            Ok(_) => {
                println!("  yt {vid}: empty streams");
                continue;
            }
            Err(e) => {
                println!("  yt {vid}: resolve FAILED ({e})");
                continue;
            }
        };
        let r_ms = t_click.elapsed().as_millis() as u64;
        // 选第一条与线上排序一致的流（测试真实 extract_audio_streams 排序）
        let chosen = &streams[0];
        match probe_stream_and_seek(&state, &chosen.url, *dur_hint, &gen_counter).await {
            Ok((o_ms, d_ms, s_ms)) => {
                let total = r_ms + o_ms + d_ms;
                yt_play_ok += 1;
                yt_resolve_ms.push(r_ms);
                yt_open_ms.push(o_ms + d_ms);
                yt_total_ms.push(total);
                if let Some(sm) = s_ms {
                    yt_seek_ms.push(sm);
                }
                println!(
                    "  yt {vid} [{}]: click_to_pcm={total}ms (resolve={r_ms}ms, open={o_ms}ms, first_pcm={d_ms}ms, seek={s_ms:?}ms)",
                    chosen.mime_type
                );
            }
            Err(e) => println!("  yt {vid} [{}]: stream FAILED ({e})", chosen.mime_type),
        }
    }

    println!("\n================ SUMMARY [{label}] ================");
    println!("P0 搜索可用率: bili={bili_ok}/{} | netease={ne_ok}/{} | youtube={yt_ok}/{}", bili_queries.len(), ne_queries.len(), yt_queries.len());
    println!("P0 起播成功率: bili={bili_play_ok}/{bili_play_attempts} | youtube={yt_play_ok}/{yt_play_attempts}");
    println!("P1 B站搜索 primary(单词TTFR): {}", fmt_stats(&bili_first_ms, 1500));
    println!("P1 B站搜索 serial3(当前全量): {}", fmt_stats(&bili_serial3_ms, 2500));
    println!("P1 网易云搜索:                {}", fmt_stats(&ne_ms, 1500));
    println!("P1 YouTube search_all:        {}", fmt_stats(&yt_ms, 1500));
    println!("P1 B站起播 click→first_pcm:   {} | pages_P50={}ms, playurl_P50={}ms, open+pcm_P50={}ms",
        fmt_stats(&bili_total_ms, 2000),
        percentile(&bili_pages_ms, 50.0),
        percentile(&bili_resolve_ms, 50.0),
        percentile(&bili_open_ms, 50.0),
    );
    println!("P1 B站 Seek:                  {}", fmt_stats(&bili_seek_ms, 1500));
    println!("P1 YouTube起播 click→pcm:     {} | resolve_P50={}ms, open+pcm_P50={}ms",
        fmt_stats(&yt_total_ms, 2000),
        percentile(&yt_resolve_ms, 50.0),
        percentile(&yt_open_ms, 50.0),
    );
    println!("P1 YouTube Seek:              {}", fmt_stats(&yt_seek_ms, 1500));
}
