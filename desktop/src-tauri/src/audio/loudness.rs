//! 单条音频响度与真实峰值测量（ITU-R BS.1770-4 K 加权 + 4× 过采样真峰值）及本地持久化缓存。
//!
//! 仅用于静态等比增益决策（目标 -18 LUFS，峰值封顶 -1 dBTP，不压缩动态范围）。

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

use crate::audio::remote::SymphoniaAudioDecoder;
use crate::error::{AppError, AppResult};

pub const TARGET_LUFS: f64 = -18.0;
pub const AUTO_NORM_TRUE_PEAK_CEILING_DB: f64 = -1.0;
pub const MANUAL_LOSSLESS_PEAK_CEILING_DB: f64 = -0.5;
pub const MIN_NORM_GAIN_DB: f64 = -12.0;
pub const MAX_NORM_GAIN_DB: f64 = 12.0;

const LOUDNESS_CACHE_FILE: &str = "loudness-cache.json";
const MAX_CACHE_ENTRIES: usize = 4_096;

/// 4× 过采样真峰值多相 FIR 每相阶数（4×12 抽头 Kaiser-Sinc）
const TP_PHASES: usize = 4;
const TP_TAPS: usize = 12;
const TP_HALF_TAPS: usize = TP_TAPS / 2;
const TP_KAISER_BETA: f64 = 7.5;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct TrackLoudnessInfo {
    pub integrated_lufs: Option<f64>,
    pub true_peak_db: Option<f64>,
    pub lra_lu: Option<f64>,
    /// "bilibili" | "youtube" | "scan"
    pub source: String,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct LoudnessCacheStore {
    entries: HashMap<String, TrackLoudnessInfo>,
}

static CACHE_LOCK: OnceLock<Mutex<Option<(PathBuf, LoudnessCacheStore)>>> = OnceLock::new();

fn cache_mutex() -> &'static Mutex<Option<(PathBuf, LoudnessCacheStore)>> {
    CACHE_LOCK.get_or_init(|| Mutex::new(None))
}

fn now_unix_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

pub fn cache_path_for_dir(app_data_dir: &Path) -> PathBuf {
    app_data_dir.join(LOUDNESS_CACHE_FILE)
}

fn is_bili_placeholder_value(v: f64) -> bool {
    !v.is_finite() || (v - 0.001).abs() < 1e-6
}

/// 清洗 B 站未测出响度时返回的 `0.001` 占位脏值，避免误压 -12 dB 或阻止本地扫描
fn sanitize_loudness_info(mut info: TrackLoudnessInfo) -> Option<TrackLoudnessInfo> {
    if info.source.eq_ignore_ascii_case("bilibili") {
        info.integrated_lufs = info
            .integrated_lufs
            .filter(|&v| !is_bili_placeholder_value(v) && v < 0.0);
        info.true_peak_db = info
            .true_peak_db
            .filter(|&v| !is_bili_placeholder_value(v));
        info.lra_lu = info
            .lra_lu
            .filter(|&v| !is_bili_placeholder_value(v) && v >= 0.0);
    }
    if info.integrated_lufs.is_some() || info.true_peak_db.is_some() {
        Some(info)
    } else {
        None
    }
}

fn load_store_from_disk(path: &Path) -> LoudnessCacheStore {
    let Ok(bytes) = std::fs::read(path) else {
        return LoudnessCacheStore::default();
    };
    let mut store: LoudnessCacheStore = serde_json::from_slice(&bytes).unwrap_or_default();
    store.entries = store
        .entries
        .into_iter()
        .filter_map(|(k, v)| sanitize_loudness_info(v).map(|clean| (k, clean)))
        .collect();
    store
}

fn persist_store_to_disk(path: &Path, store: &LoudnessCacheStore) -> AppResult<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| AppError::Other(e.to_string()))?;
    }
    let tmp = path.with_extension("json.tmp");
    let data = serde_json::to_vec(store).map_err(|e| AppError::Other(e.to_string()))?;
    std::fs::write(&tmp, data).map_err(|e| AppError::Other(e.to_string()))?;
    if let Err(err) = std::fs::rename(&tmp, path) {
        // Windows 目标存在时 rename 可能失败，回退为覆盖写入
        let _ = std::fs::remove_file(path);
        std::fs::rename(&tmp, path).map_err(|_| AppError::Other(err.to_string()))?;
    }
    Ok(())
}

fn ensure_loaded<'a>(
    guard: &'a mut Option<(PathBuf, LoudnessCacheStore)>,
    path: &Path,
) -> &'a mut LoudnessCacheStore {
    let needs_load = guard
        .as_ref()
        .is_none_or(|(loaded_path, _)| loaded_path != path);
    if needs_load {
        *guard = Some((path.to_path_buf(), load_store_from_disk(path)));
    }
    &mut guard.as_mut().expect("cache loaded").1
}

pub fn get_cached_loudness(path: &Path, track_key: &str) -> Option<TrackLoudnessInfo> {
    let key = track_key.trim();
    if key.is_empty() {
        return None;
    }
    let mut guard = cache_mutex().lock().ok()?;
    let store = ensure_loaded(&mut guard, path);
    store.entries.get(key).cloned()
}

pub fn put_cached_loudness(
    path: &Path,
    track_key: &str,
    mut info: TrackLoudnessInfo,
) -> AppResult<TrackLoudnessInfo> {
    let key = track_key.trim();
    if key.is_empty() {
        return Ok(info);
    }
    info.updated_at = now_unix_ms();
    let Some(mut info) = sanitize_loudness_info(info) else {
        return Ok(TrackLoudnessInfo {
            integrated_lufs: None,
            true_peak_db: None,
            lra_lu: None,
            source: "bilibili".into(),
            updated_at: now_unix_ms(),
        });
    };
    // 保留有效字段：避免低信息源（如仅有 loudnessDb 的平台元数据）覆盖本地扫描的真峰值
    let mut guard = cache_mutex()
        .lock()
        .map_err(|_| AppError::Other("Loudness cache lock poisoned".into()))?;
    let store = ensure_loaded(&mut guard, path);
    if let Some(existing) = store.entries.get(key) {
        if info.integrated_lufs.is_none() {
            info.integrated_lufs = existing.integrated_lufs;
        }
        if info.true_peak_db.is_none() {
            info.true_peak_db = existing.true_peak_db;
        }
        if info.lra_lu.is_none() {
            info.lra_lu = existing.lra_lu;
        }
    }
    store.entries.insert(key.to_string(), info.clone());
    if store.entries.len() > MAX_CACHE_ENTRIES {
        let mut pairs: Vec<(String, i64)> = store
            .entries
            .iter()
            .map(|(k, v)| (k.clone(), v.updated_at))
            .collect();
        pairs.sort_by_key(|(_, ts)| *ts);
        let remove_count = store.entries.len().saturating_sub(MAX_CACHE_ENTRIES);
        for (old_key, _) in pairs.into_iter().take(remove_count) {
            store.entries.remove(&old_key);
        }
    }
    persist_store_to_disk(path, store)?;
    Ok(info)
}

/// 根据综合响度与真实峰值计算静态归一化增益（dB）
pub fn compute_normalization_gain_db(info: &TrackLoudnessInfo) -> f64 {
    let Some(lufs) = info.integrated_lufs.filter(|v| v.is_finite()) else {
        return 0.0;
    };
    let raw_db = (TARGET_LUFS - lufs).clamp(MIN_NORM_GAIN_DB, MAX_NORM_GAIN_DB);
    match info.true_peak_db.filter(|v| v.is_finite()) {
        Some(tp_db) => raw_db.min(AUTO_NORM_TRUE_PEAK_CEILING_DB - tp_db),
        None => raw_db,
    }
}

/// 计算在给定归一化增益下，手动还能无损增强的上限百分比（例如 157%）
pub fn compute_max_lossless_boost_pct(info: &TrackLoudnessInfo, applied_norm_db: f64) -> Option<u32> {
    let tp_db = info.true_peak_db.filter(|v| v.is_finite())?;
    let headroom_db = (MANUAL_LOSSLESS_PEAK_CEILING_DB - (tp_db + applied_norm_db)).max(0.0);
    let pct = (10.0_f64.powf(headroom_db / 20.0) * 100.0).floor();
    Some(pct.clamp(100.0, 1000.0) as u32)
}

// ---------------------------------------------------------------------------
// ITU-R BS.1770-4 K 加权滤波器与 4× 真峰值测量
// ---------------------------------------------------------------------------

#[derive(Clone, Copy)]
struct Biquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
    x1: f64,
    x2: f64,
    y1: f64,
    y2: f64,
}

impl Biquad {
    fn k_weight_stage1(sample_rate: f64) -> Self {
        let f0 = 1681.974450955533_f64;
        let g = 3.999843853973347_f64;
        let q = 0.7071752369554196_f64;
        let k = (std::f64::consts::PI * f0 / sample_rate).tan();
        let vh = 10.0_f64.powf(g / 20.0);
        let vb = vh.powf(0.4996667741545416);
        let a0 = 1.0 + k / q + k * k;
        Self {
            b0: (vh + vb * k / q + k * k) / a0,
            b1: 2.0 * (k * k - vh) / a0,
            b2: (vh - vb * k / q + k * k) / a0,
            a1: 2.0 * (k * k - 1.0) / a0,
            a2: (1.0 - k / q + k * k) / a0,
            x1: 0.0,
            x2: 0.0,
            y1: 0.0,
            y2: 0.0,
        }
    }

    fn k_weight_stage2(sample_rate: f64) -> Self {
        let f0 = 38.13547087602444_f64;
        let q = 0.5003270373238773_f64;
        let k = (std::f64::consts::PI * f0 / sample_rate).tan();
        let a0 = 1.0 + k / q + k * k;
        Self {
            b0: 1.0,
            b1: -2.0,
            b2: 1.0,
            a1: 2.0 * (k * k - 1.0) / a0,
            a2: (1.0 - k / q + k * k) / a0,
            x1: 0.0,
            x2: 0.0,
            y1: 0.0,
            y2: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, x: f64) -> f64 {
        let y = self.b0 * x + self.b1 * self.x1 + self.b2 * self.x2 - self.a1 * self.y1
            - self.a2 * self.y2;
        self.x2 = self.x1;
        self.x1 = x;
        self.y2 = self.y1;
        self.y1 = y;
        y
    }
}

fn bessel_i0(x: f64) -> f64 {
    let mut sum = 1.0;
    let mut term = 1.0;
    let half_x_sq = (x * 0.5) * (x * 0.5);
    for k in 1..=25 {
        let kf = k as f64;
        term *= half_x_sq / (kf * kf);
        sum += term;
        if term < sum * 1e-15 {
            break;
        }
    }
    sum
}

/// 构建 4× 过采样 Kaiser-Sinc 多相表（phases 1..3 用于样本间插值峰值）
fn build_tp_fir_table() -> [[f64; TP_TAPS]; TP_PHASES] {
    let inv_i0 = 1.0 / bessel_i0(TP_KAISER_BETA);
    let cutoff = 0.92_f64;
    let half = TP_HALF_TAPS as f64;
    let mut table = [[0.0_f64; TP_TAPS]; TP_PHASES];
    for (p, row) in table.iter_mut().enumerate() {
        let frac = p as f64 / TP_PHASES as f64;
        let mut sum = 0.0;
        for (k, slot) in row.iter_mut().enumerate() {
            let d = (TP_HALF_TAPS as i32 - 1 - k as i32) as f64 + frac;
            let u = d / half;
            let window = if u.abs() >= 1.0 {
                0.0
            } else {
                let arg = (1.0 - u * u).max(0.0).sqrt();
                bessel_i0(TP_KAISER_BETA * arg) * inv_i0
            };
            let x = std::f64::consts::PI * d * cutoff;
            let sinc = if x.abs() < 1e-12 {
                cutoff
            } else {
                x.sin() / (std::f64::consts::PI * d)
            };
            let w = sinc * window;
            *slot = w;
            sum += w;
        }
        if sum.abs() > 1e-12 {
            for slot in row.iter_mut() {
                *slot /= sum;
            }
        }
    }
    table
}

fn channel_weight(channel: usize, total_channels: usize) -> f64 {
    if total_channels >= 6 {
        match channel {
            0..=2 => 1.0,
            3 => 0.0, // LFE
            4..=5 => 1.41,
            _ => 1.0,
        }
    } else if total_channels == 5 {
        match channel {
            0..=2 => 1.0,
            3..=4 => 1.41,
            _ => 1.0,
        }
    } else {
        1.0
    }
}

pub struct LoudnessMeter {
    channels: usize,
    step_frames: usize,
    stage1: Vec<Biquad>,
    stage2: Vec<Biquad>,
    weights: Vec<f64>,
    /// 4 个 100ms 子块的每声道平方和（组成 400ms 滑动门控块，75% 重叠）
    ring_steps: Vec<Vec<f64>>,
    ring_counts: [usize; 4],
    ring_idx: usize,
    filled_steps: usize,
    step_accum: Vec<f64>,
    step_frames_accum: usize,
    /// 所有 400ms 块的加权均方能量
    block_energies: Vec<f64>,
    /// 3 秒短时块（30 个 100ms 步长）用于 LRA 估算
    short_term_window: std::collections::VecDeque<f64>,
    short_term_lufs: Vec<f64>,
    /// 4× 真峰值 FIR 延迟线（每声道 TP_TAPS）
    tp_table: [[f64; TP_TAPS]; TP_PHASES],
    tp_hist: Vec<[f64; TP_TAPS]>,
    tp_pos: usize,
    max_peak: f64,
    total_frames: u64,
}

impl LoudnessMeter {
    pub fn new(sample_rate: u32, channels: usize) -> Self {
        let ch = channels.max(1);
        let sr = f64::from(sample_rate.max(1));
        let step_frames = ((sr * 0.1).round() as usize).max(1);
        let stage1 = (0..ch).map(|_| Biquad::k_weight_stage1(sr)).collect();
        let stage2 = (0..ch).map(|_| Biquad::k_weight_stage2(sr)).collect();
        let weights = (0..ch).map(|i| channel_weight(i, ch)).collect();
        let ring_steps = (0..4).map(|_| vec![0.0; ch]).collect();
        Self {
            channels: ch,
            step_frames,
            stage1,
            stage2,
            weights,
            ring_steps,
            ring_counts: [0; 4],
            ring_idx: 0,
            filled_steps: 0,
            step_accum: vec![0.0; ch],
            step_frames_accum: 0,
            block_energies: Vec::new(),
            short_term_window: std::collections::VecDeque::with_capacity(30),
            short_term_lufs: Vec::new(),
            tp_table: build_tp_fir_table(),
            tp_hist: vec![[0.0; TP_TAPS]; ch],
            tp_pos: 0,
            max_peak: 0.0,
            total_frames: 0,
        }
    }

    pub fn push_frame(&mut self, frame: &[f32]) {
        self.total_frames = self.total_frames.saturating_add(1);
        let next_pos = (self.tp_pos + 1) % TP_TAPS;
        for ch in 0..self.channels {
            let s = f64::from(frame.get(ch).copied().unwrap_or(0.0));
            let abs_s = s.abs();
            if abs_s > self.max_peak {
                self.max_peak = abs_s;
            }
            // 更新真峰值延迟线并计算 3 个插值相位
            let hist = &mut self.tp_hist[ch];
            hist[next_pos] = s;
            if self.total_frames >= TP_TAPS as u64 {
                for p in 1..TP_PHASES {
                    let row = &self.tp_table[p];
                    let mut acc = 0.0;
                    for (k, &coef) in row.iter().enumerate() {
                        let idx = (next_pos + 1 + k) % TP_TAPS;
                        acc += hist[idx] * coef;
                    }
                    let abs_acc = acc.abs();
                    if abs_acc > self.max_peak {
                        self.max_peak = abs_acc;
                    }
                }
            }

            let y1 = self.stage1[ch].process(s);
            let y2 = self.stage2[ch].process(y1);
            self.step_accum[ch] += y2 * y2;
        }
        self.tp_pos = next_pos;
        self.step_frames_accum += 1;
        if self.step_frames_accum >= self.step_frames {
            self.flush_step();
        }
    }

    fn flush_step(&mut self) {
        if self.step_frames_accum == 0 {
            return;
        }
        let mut step_weighted_energy = 0.0;
        for ch in 0..self.channels {
            self.ring_steps[self.ring_idx][ch] = self.step_accum[ch];
            step_weighted_energy +=
                self.weights[ch] * (self.step_accum[ch] / self.step_frames_accum as f64);
            self.step_accum[ch] = 0.0;
        }
        self.ring_counts[self.ring_idx] = self.step_frames_accum;
        self.step_frames_accum = 0;
        self.ring_idx = (self.ring_idx + 1) % 4;
        self.filled_steps = (self.filled_steps + 1).min(4);

        if self.filled_steps == 4 {
            let frames_total: usize = self.ring_counts.iter().sum();
            if frames_total > 0 {
                let mut energy = 0.0;
                for ch in 0..self.channels {
                    let sum_sq: f64 = self.ring_steps.iter().map(|s| s[ch]).sum();
                    energy += self.weights[ch] * (sum_sq / frames_total as f64);
                }
                self.block_energies.push(energy);
            }
        }

        // 3s 短时块用于 LRA
        if self.short_term_window.len() == 30 {
            self.short_term_window.pop_front();
        }
        self.short_term_window.push_back(step_weighted_energy);
        if self.short_term_window.len() == 30 {
            let avg = self.short_term_window.iter().sum::<f64>() / 30.0;
            if avg > 0.0 {
                self.short_term_lufs.push(-0.691 + 10.0 * avg.log10());
            }
        }
    }

    pub fn finalize(mut self, source: &str) -> TrackLoudnessInfo {
        if self.step_frames_accum > 0 && self.block_energies.is_empty() {
            let mut energy = 0.0;
            for ch in 0..self.channels {
                energy += self.weights[ch] * (self.step_accum[ch] / self.step_frames_accum as f64);
            }
            if energy > 0.0 {
                self.block_energies.push(energy);
            }
        }

        let integrated_lufs = compute_gated_lufs(&self.block_energies);
        let lra_lu = compute_lra(&self.short_term_lufs);
        let true_peak_db = if self.max_peak > 1e-12 {
            Some(20.0 * self.max_peak.log10())
        } else {
            None
        };

        TrackLoudnessInfo {
            integrated_lufs,
            true_peak_db,
            lra_lu,
            source: source.to_string(),
            updated_at: now_unix_ms(),
        }
    }
}

fn energy_to_lufs(energy: f64) -> f64 {
    -0.691 + 10.0 * energy.max(1e-20).log10()
}

fn compute_gated_lufs(block_energies: &[f64]) -> Option<f64> {
    if block_energies.is_empty() {
        return None;
    }
    // 绝对门限 -70 LUFS
    let abs_threshold = 10.0_f64.powf((-70.0 + 0.691) / 10.0);
    let abs_gated: Vec<f64> = block_energies
        .iter()
        .copied()
        .filter(|&e| e > abs_threshold)
        .collect();
    if abs_gated.is_empty() {
        return None;
    }
    let abs_mean = abs_gated.iter().sum::<f64>() / abs_gated.len() as f64;
    let rel_threshold = 10.0_f64.powf((energy_to_lufs(abs_mean) - 10.0 + 0.691) / 10.0);
    let rel_gated: Vec<f64> = abs_gated
        .into_iter()
        .filter(|&e| e > rel_threshold)
        .collect();
    if rel_gated.is_empty() {
        return Some(energy_to_lufs(abs_mean));
    }
    let rel_mean = rel_gated.iter().sum::<f64>() / rel_gated.len() as f64;
    Some(energy_to_lufs(rel_mean))
}

fn compute_lra(short_term_lufs: &[f64]) -> Option<f64> {
    if short_term_lufs.len() < 2 {
        return None;
    }
    let abs_gated: Vec<f64> = short_term_lufs
        .iter()
        .copied()
        .filter(|&l| l > -70.0)
        .collect();
    if abs_gated.len() < 2 {
        return None;
    }
    let mean_energy = abs_gated
        .iter()
        .map(|&l| 10.0_f64.powf((l + 0.691) / 10.0))
        .sum::<f64>()
        / abs_gated.len() as f64;
    let rel_thresh = energy_to_lufs(mean_energy) - 20.0;
    let mut gated: Vec<f64> = abs_gated
        .into_iter()
        .filter(|&l| l > rel_thresh)
        .collect();
    if gated.len() < 2 {
        return None;
    }
    gated.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
    let p10 = gated[((gated.len() - 1) as f64 * 0.10).round() as usize];
    let p95 = gated[((gated.len() - 1) as f64 * 0.95).round() as usize];
    Some((p95 - p10).max(0.0))
}

/// 扫描本地音频文件并计算综合响度 / 真实峰值 / LRA
pub fn analyze_audio_file(path: &Path) -> AppResult<TrackLoudnessInfo> {
    use crate::audio::pcm::PcmSource;
    let mut decoder = SymphoniaAudioDecoder::new_file(path)
        .map_err(|e| AppError::Audio(format!("Failed to open audio for loudness scan: {e}")))?;
    let channels = usize::from(decoder.channels().max(1));
    let sample_rate = decoder.sample_rate().max(1);
    let mut meter = LoudnessMeter::new(sample_rate, channels);
    let mut frame = vec![0.0f32; channels];
    let mut count = 0usize;
    while let Some(sample) = decoder.next() {
        frame[count] = sample;
        count += 1;
        if count == channels {
            meter.push_frame(&frame);
            count = 0;
        }
    }
    Ok(meter.finalize("scan"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stereo_1khz_sine_measures_expected_lufs_and_peak() {
        let sr = 48_000u32;
        let amp = 0.5_f32; // -6.02 dBFS peak
        let mut meter = LoudnessMeter::new(sr, 2);
        let frames = sr as usize * 2;
        for n in 0..frames {
            let v = amp * (2.0 * std::f64::consts::PI * 997.0 * n as f64 / f64::from(sr)).sin() as f32;
            meter.push_frame(&[v, v]);
        }
        let info = meter.finalize("scan");
        let tp = info.true_peak_db.expect("true peak");
        let lufs = info.integrated_lufs.expect("lufs");
        assert!(
            (tp - (-6.02)).abs() < 0.3,
            "expected true peak ~-6.02 dBTP, got {tp:.2}"
        );
        // 双声道 997Hz 等幅正弦 (-6.02 dBFS peak, -9.03 dBFS RMS each):
        // BS.1770 立体声能量求和后 ≈ -6.02 LUFS（±0.5 LU）
        assert!(
            (lufs - (-6.02)).abs() < 0.8,
            "expected stereo 997Hz sine ~-6.02 LUFS, got {lufs:.2}"
        );
    }

    #[test]
    fn normalization_gain_respects_peak_ceiling() {
        // 动态很宽的录音：综合响度轻(-24)，但峰值已经很高(-2.0)
        let dynamic = TrackLoudnessInfo {
            integrated_lufs: Some(-24.0),
            true_peak_db: Some(-2.0),
            lra_lu: Some(18.0),
            source: "scan".into(),
            updated_at: 0,
        };
        let norm_db = compute_normalization_gain_db(&dynamic);
        assert!(
            (norm_db - 1.0).abs() < 1e-6,
            "should stop at -1 dBTP ceiling (+1 dB), got {norm_db}"
        );
        let max_boost = compute_max_lossless_boost_pct(&dynamic, norm_db).unwrap();
        // (-0.5 - (-2.0 + 1.0)) = 0.5 dB -> ~105%
        assert!((104..=107).contains(&max_boost), "got {max_boost}");

        // 响度过大的录音：应该自动压低
        let loud = TrackLoudnessInfo {
            integrated_lufs: Some(-10.0),
            true_peak_db: Some(-0.2),
            lra_lu: Some(6.0),
            source: "bilibili".into(),
            updated_at: 0,
        };
        assert!((compute_normalization_gain_db(&loud) - (-8.0)).abs() < 1e-6);
    }

    #[test]
    fn bilibili_placeholder_0001_values_are_stripped() {
        let placeholder_all = TrackLoudnessInfo {
            integrated_lufs: Some(0.001),
            true_peak_db: Some(0.001),
            lra_lu: Some(0.001),
            source: "bilibili".into(),
            updated_at: 0,
        };
        assert!(sanitize_loudness_info(placeholder_all).is_none());

        let placeholder_peak_only = TrackLoudnessInfo {
            integrated_lufs: Some(-17.8),
            true_peak_db: Some(0.001),
            lra_lu: Some(8.1),
            source: "bilibili".into(),
            updated_at: 0,
        };
        let cleaned = sanitize_loudness_info(placeholder_peak_only).expect("valid lufs kept");
        assert_eq!(cleaned.integrated_lufs, Some(-17.8));
        assert_eq!(cleaned.true_peak_db, None);
    }
}
