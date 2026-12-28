"""Schnabel Beethoven Op. 109 Mvt 1 BGM + whisper-subtle tactile UI foley engine for Mov. demo film."""

from pathlib import Path
import numpy as np
from scipy import signal
from scipy.io import wavfile

REPO = Path(__file__).resolve().parents[2]
BGM_WAV = REPO / ".tmp" / "demo_clips" / "schnabel_op109_m1_bgm.wav"


def compose(
    path,
    duration=228.6,
    tap_events=(),
    click_events=(),
    swipe_events=(),
    sync_events=(),
    bgm_path=BGM_WAV,
):
    """Mix Artur Schnabel's Beethoven Op. 109 Mvt 1 with whisper-soft spatial UI cues."""
    rate = 48000
    rng = np.random.default_rng(109)
    total_samples = int(round(duration * rate))

    # 1. Load Schnabel Op. 109 Mvt 1 BGM (full dynamic range, warm natural phrasing)
    bgm_sr, bgm_raw = wavfile.read(bgm_path)
    bgm = bgm_raw.astype(np.float64) / 32768.0
    if bgm.ndim == 1:
        bgm = np.column_stack((bgm, bgm))
    if bgm_sr != rate:
        g = np.gcd(bgm_sr, rate)
        bgm = signal.resample_poly(bgm, rate // g, bgm_sr // g, axis=0)

    mix = np.zeros((total_samples, 2), dtype=np.float64)
    n_copy = min(total_samples, len(bgm))
    mix[:n_copy] = bgm[:n_copy] * 0.94

    # 2. Whisper-subtle tactile SFX bed (kept ~24 dB below piano peaks so music leads)
    sfx = np.zeros((total_samples, 2), dtype=np.float64)

    def add_mono(t, wave, pan=0.0):
        start = int(round(t * rate))
        if start < 0 or start >= total_samples:
            return
        n = min(total_samples - start, len(wave))
        if n <= 0:
            return
        p = float(np.clip(pan, -1.0, 1.0))
        gains = np.sqrt([0.5 - p * 0.5, 0.5 + p * 0.5])
        sfx[start : start + n] += wave[:n, None] * gains

    def add_stereo(t, stereo_wave):
        start = int(round(t * rate))
        if start < 0 or start >= total_samples:
            return
        n = min(total_samples - start, len(stereo_wave))
        if n <= 0:
            return
        sfx[start : start + n] += stereo_wave[:n]

    def bp_noise(n_samp, low, high, order=2):
        sos = signal.butter(order, [low, high], fs=rate, btype="bandpass", output="sos")
        return signal.sosfilt(sos, rng.standard_normal(n_samp))

    # Soft fingertip taps on phone
    for ev in tap_events:
        t, pan = ev if isinstance(ev, tuple) else (ev, 0.0)
        x = np.arange(int(0.065 * rate)) / rate
        body = np.sin(2.0 * np.pi * (210.0 * np.exp(-x * 40.0) + 100.0) * x) * np.exp(-x * 65.0)
        skin = bp_noise(len(x), 650, 2400) * np.exp(-x * 160.0)
        add_mono(t, 0.048 * (0.75 * body + 0.25 * skin) * (1.0 - np.exp(-x * 800.0)), pan)

    # Crisp muted mouse clicks on desktop
    for ev in click_events:
        t, pan = ev if isinstance(ev, tuple) else (ev, 0.0)
        x = np.arange(int(0.045 * rate)) / rate
        click = (
            0.55 * bp_noise(len(x), 1400, 4800) * np.exp(-x * 260.0)
            + 0.45 * np.sin(2.0 * np.pi * 1650.0 * x) * np.exp(-x * 220.0)
        )
        add_mono(t, 0.036 * click, pan)

    # Silky low-level directional air swipes
    for ev in swipe_events:
        t, direction = ev if isinstance(ev, tuple) else (ev, "neutral")
        dur = 0.42
        x = np.arange(int(dur * rate)) / rate
        env = np.sin(np.pi * x / dur) ** 2.6
        air = bp_noise(len(x), 240, 1200) * env * 0.032
        if direction == "left":
            pan_c = np.linspace(0.42, -0.42, len(x))
        elif direction == "right":
            pan_c = np.linspace(-0.42, 0.42, len(x))
        else:
            pan_c = np.zeros_like(x)
        add_stereo(
            t - 0.14,
            np.column_stack((air * np.sqrt(0.5 - pan_c * 0.5), air * np.sqrt(0.5 + pan_c * 0.5))),
        )

    # Delicate spatial shimmer for Cloud Sync bridge (L -> R)
    for t in sync_events:
        dur = 1.40
        x = np.arange(int(dur * rate)) / rate
        u = x / dur
        pan_c = np.linspace(-0.68, 0.68, len(x))
        air = bp_noise(len(x), 550, 2200) * (np.sin(np.pi * u) ** 2.0) * 0.038
        add_stereo(
            t,
            np.column_stack((air * np.sqrt(0.5 - pan_c * 0.5), air * np.sqrt(0.5 + pan_c * 0.5))),
        )

    mix += sfx

    # Smooth entrance & natural hall-decay fade-out at exact film end
    fi = int(0.18 * rate)
    fo = int(2.60 * rate)
    mix[:fi] *= np.linspace(0.0, 1.0, fi)[:, None] ** 1.4
    mix[-fo:] *= np.linspace(1.0, 0.0, fo)[:, None] ** 1.8

    # Gentle safety ceiling (-1.0 dB) preserving Schnabel's full musical dynamics
    peak = np.max(np.abs(mix))
    if peak > 0.89:
        mix *= 0.89 / peak

    wavfile.write(path, rate, (mix * 32767.0).astype("<i2"))
