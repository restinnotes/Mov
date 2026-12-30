"""Mov. Overview Promo — English Edition (v0.2.0, Lipatti BWV 825 V. Menuet I & II, 147.60s, 1920x1080 @ 60fps).

Uses fresh English recordings from .tmp/promo_en_raw/{android,desktop} with graceful fallback
to Scheme D/C assets for any unrecorded clips. Does NOT overwrite the Chinese promo files.

Usage:
  python docs/motion/lipatti_tour_c_en.py preview   # render 16-scene contact sheet in ~5s
  python docs/motion/lipatti_tour_c_en.py           # render 60fps master MP4, cover, web <25 MiB MP4 & QA sheet
"""
from __future__ import annotations

from functools import lru_cache
from pathlib import Path
import subprocess as sp
import sys

import av
import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

REPO = Path(__file__).resolve().parents[2]
TMP = REPO / ".tmp"
E_AND = TMP / "promo_en_raw" / "android"
E_DESK = TMP / "promo_en_raw" / "desktop"
D_AND = TMP / "promo_d_raw" / "android"
D_DESK = TMP / "promo_d_raw" / "desktop"
C_AND = TMP / "promo_c_raw" / "android"
C_DESK = TMP / "promo_c_raw" / "desktop"
V6_AND = TMP / "promo_v6_raw" / "android"
V5_AND = TMP / "promo_v5_raw" / "android"
V5_DESK = TMP / "promo_v5_raw" / "desktop"
V4_AND = TMP / "promo_v4_raw" / "android"
V3_DESK = TMP / "promo_v3_raw" / "desktop"
V3_AND = TMP / "promo_v3_raw" / "android"

WORK = TMP / "lipatti_promo_en"
WORK.mkdir(parents=True, exist_ok=True)
OUT = REPO / "dist" / "mov-feature-tour"
OUT.mkdir(parents=True, exist_ok=True)
WEB_OUT = REPO / "website" / "assets"
ICON_DIR = TMP / "scheme_b_icons"
BRAND_ICON_DIR = TMP / "lipatti_promo" / "icons"

AUDIO = TMP / "lipatti_promo" / "lipatti_l049_m05_norm.wav"
AUDIO_SRC = Path(r"D:\music-video-pipeline\lipatti_complete_works\tracks\PH17011\L049-m05.flac")

APP_VERSION = "v0.2.0"

cv2.setNumThreads(4)
W, H, FPS = 1920, 1080, 60
FONT_DIR = Path("C:/Windows/Fonts")
SANS = "segoeui.ttf"
BOLD = "segoeuib.ttf"
ROMAN = "georgia.ttf"
GB = "georgiab.ttf"

GOLD = "#f0ba78"
INK = "#f5efe6"
SOFT = "#c9bfb3"
DIM_INK = "#9d9082"
RING_RGB = (232, 184, 108)
CARD_BG = (38, 31, 25, 240)
CARD_BORDER = (232, 184, 108, 128)
BADGE_BG = (214, 146, 62, 245)

AND_CROP = (0, 132, 1280, 2448)
DESK_RECT = (64, 182, 1248, 780)
AND_RECT = (1432, 152, 424, 810)

MEDIA: dict[str, Path] = {}
for folder in (E_AND, E_DESK, D_AND, D_DESK, C_AND, C_DESK, V6_AND, V5_AND, V5_DESK, V4_AND, V3_DESK, V3_AND):
    if not folder.exists():
        continue
    for ext in ("*.mp4", "*.png", "*.webp"):
        for path in folder.glob(ext):
            MEDIA.setdefault(path.name, path)
            MEDIA.setdefault(path.stem, path)


@lru_cache(64)
def font(name: str, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(FONT_DIR / name), size)


@lru_cache(64)
def load_icon(name: str, size: int) -> Image.Image:
    p = ICON_DIR / f"{name}.png"
    if not p.exists():
        p = BRAND_ICON_DIR / f"{name}.png"
    return Image.open(p).convert("RGBA").resize((size, size), Image.Resampling.LANCZOS)


@lru_cache(8)
def mov_logo(n: int) -> Image.Image:
    a = Image.open(REPO / "icon" / "mov-light.png").convert("RGBA")
    w = a.width
    a = a.crop(tuple(round(w * z) for z in (0.061, 0.064, 0.94, 0.941))).resize((n, n), Image.Resampling.LANCZOS)
    mask = Image.new("L", (n * 4, n * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 4 * n - 1, 4 * n - 1), round(n * 1.04), fill=255)
    a.putalpha(mask.resize((n, n), Image.Resampling.LANCZOS))
    return a


def ease(k: float) -> float:
    k = max(0.0, min(1.0, k))
    return k * k * (3.0 - 2.0 * k)


def brief_alpha(t: float, start: float, hold: float = 2.0, fade: float = 0.35) -> float:
    if t < start or t > start + fade + hold + fade:
        return 0.0
    if t < start + fade:
        return ease((t - start) / fade)
    if t <= start + fade + hold:
        return 1.0
    return ease(1.0 - (t - start - fade - hold) / fade)


def pil_to_bgra(im: Image.Image) -> np.ndarray:
    arr = np.asarray(im.convert("RGBA"))
    return arr[:, :, [2, 1, 0, 3]].copy()


def blit_bgra(dst: np.ndarray, sprite_bgra: np.ndarray, x: int, y: int, alpha: float = 1.0) -> None:
    if alpha <= 0.005:
        return
    sh, sw = sprite_bgra.shape[:2]
    x0, y0 = max(0, x), max(0, y)
    x1, y1 = min(W, x + sw), min(H, y + sh)
    if x1 <= x0 or y1 <= y0:
        return
    sub = sprite_bgra[y0 - y : y1 - y, x0 - x : x1 - x]
    a = sub[:, :, 3:4].astype(np.uint16)
    if alpha < 0.999:
        a = (a * int(round(alpha * 256))) >> 8
    reg = dst[y0:y1, x0:x1]
    inv = np.uint16(255) - a
    np.copyto(reg, ((sub[:, :, :3].astype(np.uint16) * a + reg.astype(np.uint16) * inv + 127) // 255).astype(np.uint8))


@lru_cache(4)
def make_bg(theme: str = "charcoal") -> np.ndarray:
    y, x = np.ogrid[:H, :W]
    if theme == "bronze":
        a, b = np.array((40, 31, 24)), np.array((18, 14, 11))
    else:
        a, b = np.array((36, 30, 24)), np.array((17, 14, 12))
    z = np.clip(np.sqrt(((x - 520) / 1550) ** 2 + ((y - 310) / 1280) ** 2), 0, 1)
    pix = a + (b - a) * z[:, :, None]
    pix += np.random.default_rng(77).normal(0, 0.8, (H, W, 1))
    im = Image.fromarray(pix.clip(0, 255).astype("uint8")).convert("RGBA")
    grooves = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gr = ImageDraw.Draw(grooves)
    for ra in range(420, 1220, 18):
        gr.ellipse([1860 - ra, 1180 - ra, 1860 + ra, 1180 + ra], outline=(240, 186, 120, 13), width=1)
    im = Image.alpha_composite(im, grooves)
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse((280, 110, 1640, 970), fill=(214, 146, 62, 18))
    im = Image.alpha_composite(im, glow.filter(ImageFilter.GaussianBlur(radius=95)))
    return cv2.cvtColor(np.asarray(im.convert("RGB")), cv2.COLOR_RGB2BGR)


@lru_cache(16)
def rounded_mask_u8(w: int, h: int, r: int) -> np.ndarray:
    mask = np.zeros((h, w), np.uint8)
    cv2.rectangle(mask, (0, r), (w - 1, h - r - 1), 255, -1)
    cv2.rectangle(mask, (r, 0), (w - r - 1, h - 1), 255, -1)
    for xx in (r, w - r - 1):
        for yy in (r, h - r - 1):
            cv2.circle(mask, (xx, yy), r, 255, -1, cv2.LINE_AA)
    return mask


@lru_cache(24)
def shadow_bezel_cache(w: int, h: int, radius: int):
    sh = Image.new("RGBA", (w + 64, h + 64), (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle((32, 36, 32 + w, 36 + h), radius=radius + 2, fill=(0, 0, 0, 160))
    sh = sh.filter(ImageFilter.GaussianBlur(radius=16))
    bz = Image.new("RGBA", (w + 8, h + 8), (0, 0, 0, 0))
    ImageDraw.Draw(bz).rounded_rectangle((0, 0, w + 7, h + 7), radius=radius + 4, fill=(76, 62, 50, 255), outline=(240, 186, 120, 82), width=2)
    return pil_to_bgra(sh), pil_to_bgra(bz)


def place_frame(canvas: np.ndarray, frame_bgr: np.ndarray, dst: tuple[int, int, int, int], radius: int, draw_chrome: bool = True) -> None:
    x, y, w, h = dst
    if draw_chrome:
        sh_bgra, bz_bgra = shadow_bezel_cache(w, h, radius)
        blit_bgra(canvas, sh_bgra, x - 32, y - 32)
        blit_bgra(canvas, bz_bgra, x - 4, y - 4)
    ph, pw = frame_bgr.shape[:2]
    pic = cv2.resize(frame_bgr, (w, h), interpolation=cv2.INTER_AREA if pw > w else cv2.INTER_CUBIC)
    m = rounded_mask_u8(w, h, radius)
    reg = canvas[y : y + h, x : x + w]
    cv2.copyTo(pic, m, reg)


@lru_cache(48)
def header_sprite(tag: str, headline: str, tag_icon: str = "", right_icons: tuple = (), right_chip: str = "") -> np.ndarray:
    ov = Image.new("RGBA", (W, 118), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    ft_b, ft_t, ft_h = font(GB, 32), font(SANS, 25), font(BOLD, 35)
    b1 = d.textbbox((0, 0), "Mov.", font=ft_b)
    b2 = d.textbbox((0, 0), tag, font=ft_t)
    icon_slot = 34 if tag_icon else 0
    pill_w = 24 + (b1[2] - b1[0]) + 16 + 2 + 16 + icon_slot + (b2[2] - b2[0]) + 24
    x0, y0, hp = 64, 34, 62
    cy = y0 + hp // 2
    outline_col = (110, 198, 240, 145) if tag_icon == "bilibili" else (240, 186, 120, 115)
    d.rounded_rectangle((x0, y0, x0 + pill_w, y0 + hp), radius=31, fill=(32, 26, 21, 238), outline=outline_col, width=2)
    cx = x0 + 24
    d.text((cx, cy), "Mov.", font=ft_b, fill=INK, anchor="lm")
    cx += (b1[2] - b1[0]) + 16
    d.line((cx, cy - 14, cx, cy + 14), fill=(240, 186, 120, 200), width=2)
    cx += 16
    if tag_icon:
        ic = load_icon(tag_icon, 26)
        ov.paste(ic, (cx, cy - 13), ic)
        cx += 34
    tag_col = "#7bd4ff" if tag_icon == "bilibili" else GOLD
    d.text((cx, cy), tag, font=ft_t, fill=tag_col, anchor="lm")
    d.text((x0 + pill_w + 26, cy), headline, font=ft_h, fill=INK, anchor="lm")

    rx1 = W - 64
    if right_icons:
        ps, gap = 48, 11
        for idx, k in enumerate(reversed(right_icons)):
            bx1 = rx1 - idx * (ps + gap)
            bx0 = bx1 - ps
            by0 = cy - ps // 2
            d.rounded_rectangle((bx0, by0, bx1, by0 + ps), radius=14, fill=(36, 30, 24, 235), outline=(102, 84, 64, 215), width=2)
            ic_name = f"{k}_dark" if k == "local" else ("more_gold" if k == "more" else k)
            ic = load_icon(ic_name, 30)
            ov.paste(ic, (bx0 + (ps - 30) // 2, by0 + (ps - 30) // 2), ic)
        rx1 -= len(right_icons) * (ps + gap) + 8
    if right_chip:
        fc = font(SANS, 22)
        bc = d.textbbox((0, 0), right_chip, font=fc)
        cw = (bc[2] - bc[0]) + 40
        rx0 = rx1 - cw
        d.rounded_rectangle((rx0, y0 + 5, rx1, y0 + hp - 5), radius=26, fill=(32, 26, 21, 225), outline=(240, 186, 120, 82), width=2)
        d.text(((rx0 + rx1) // 2, cy), right_chip, font=fc, fill=SOFT, anchor="mm")
    return pil_to_bgra(ov)


@lru_cache(8)
def label_sprite(text: str, x: int, y: int) -> tuple[np.ndarray, int, int]:
    ov = Image.new("RGBA", (220, 52), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    key = text.strip().lower()
    if key in ("windows", "android"):
        ic = load_icon(f"{key}_gold", 30)
        ov.paste(ic, (95, 11), ic)
        return pil_to_bgra(ov), x - 110, y - 26
    d.text((110, 26), text, font=font(ROMAN, 26), fill=GOLD, anchor="mm")
    return pil_to_bgra(ov), x - 110, y - 26


@lru_cache(32)
def callout_box_sprite(rect: tuple[int, int, int, int], label: str = "", label_side: str = "top", radius: int = 14) -> tuple[np.ndarray, int, int]:
    x0, y0, x1, y1 = rect
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(glow).rounded_rectangle((x0, y0, x1, y1), radius=radius, outline=(*RING_RGB, 95), width=10)
    ov = Image.alpha_composite(ov, glow.filter(ImageFilter.GaussianBlur(radius=5)))
    d = ImageDraw.Draw(ov)
    d.rounded_rectangle((x0, y0, x1, y1), radius=radius, outline=(*RING_RGB, 250), width=3)
    if label:
        fl = font(BOLD, 22)
        bb = d.textbbox((0, 0), label, font=fl)
        tw = bb[2] - bb[0]
        pw, ph = tw + 34, 42
        if label_side == "top":
            px0, py0 = x1 - pw - 12, max(120, y0 - ph - 8)
        elif label_side == "left":
            px0, py0 = max(64, x0 - pw - 14), (y0 + y1 - ph) // 2
        elif label_side == "top-left":
            px0, py0 = x0 + 8, max(120, y0 - ph - 8)
        else:
            px0, py0 = (x0 + x1 - pw) // 2, min(H - ph - 8, y1 + 10)
        d.rounded_rectangle((px0, py0, px0 + pw, py0 + ph), radius=21, fill=(32, 24, 18, 246), outline=(*RING_RGB, 235), width=2)
        d.text((px0 + pw // 2, py0 + ph // 2), label, font=fl, fill=GOLD, anchor="mm")
    bbox = ov.getbbox()
    if not bbox:
        return np.zeros((1, 1, 4), np.uint8), 0, 0
    return pil_to_bgra(ov.crop(bbox)), bbox[0], bbox[1]


def pd_rect(nx0: float, ny0: float, nx1: float, ny1: float) -> tuple[int, int, int, int]:
    x, y, w, h = DESK_RECT
    return (int(x + nx0 * w), int(y + ny0 * h), int(x + nx1 * w), int(y + ny1 * h))


def pa_rect(nx0: float, ny0: float, nx1: float, ny1: float) -> tuple[int, int, int, int]:
    x, y, w, h = AND_RECT
    return (int(x + nx0 * w), int(y + ny0 * h), int(x + nx1 * w), int(y + ny1 * h))


SCENES = [
    # 00 · Hero (0.00 - 7.20)
    {
        "start": 0.00, "end": 7.20, "kind": "hero_dual", "theme": "charcoal",
        "desk": ("desk_hero_en.png", 0.0, None), "and": ("and_hero_en.png", 0.0, None),
    },
    # 01 · Unified Queue (7.20 - 16.80)
    {
        "start": 7.20, "end": 16.80, "kind": "dual", "theme": "charcoal",
        "tag": "Unified Queue", "headline": "Recordings from every platform, in one queue",
        "icons": ("local", "bilibili", "netease", "qq", "youtube", "more"),
        "desk": ("desk_queue_en", 1.20, 5.20), "and": ("and_queue_en", 1.00, 6.80),
    },
    # 02 · Aggregate Search (16.80 - 25.40)
    {
        "start": 16.80, "end": 25.40, "kind": "dual", "theme": "charcoal",
        "tag": "Aggregate Search", "headline": "Search once, compare across every platform",
        "icons": ("bilibili", "netease", "qq", "youtube"),
        "desk": ("desk_search_agg_en", 2.80, 7.20), "and": ("and_search_agg_en", 0.20, 2.20),
        "callouts": (
            {"rect": ("desk", 0.180, 0.394, 0.910, 0.616), "label": "Best matches first", "side": "top", "start": 3.20, "hold": 2.2},
            {"rect": ("and", 0.025, 0.372, 0.975, 0.718), "label": "", "side": "top", "start": 3.20, "hold": 2.2},
        ),
    },
    # 03 · Smart Lists (25.40 - 34.70)
    {
        "start": 25.40, "end": 34.70, "kind": "dual", "theme": "charcoal",
        "tag": "Smart Lists", "headline": "Heard recordings, organized automatically",
        "icons": (),
        "desk": ("desk_smart_en", 1.80, 6.20), "and": ("and_smart_en", 0.30, 5.20),
    },
    # 04 · Browse by Work (34.70 - 44.20)
    {
        "start": 34.70, "end": 44.20, "kind": "dual", "theme": "charcoal",
        "tag": "Browse by Work", "headline": "Forgot the recording? Find it by work",
        "icons": (),
        "desk": ("desk_work_detail_en", 2.40, 7.80), "and": ("and_work_detail_en", 0.40, 6.60),
    },
    # 05 · Listening Stats (44.20 - 53.60)
    {
        "start": 44.20, "end": 53.60, "kind": "dual", "theme": "charcoal",
        "tag": "Listening Stats", "headline": "Who you heard and for how long, at a glance",
        "icons": (),
        "desk": ("desk_stats_en", 2.00, 9.00), "and": ("and_stats_en", 0.80, 6.20),
    },
    # 06 · Sleep Timer (53.60 - 61.00)
    {
        "start": 53.60, "end": 61.00, "kind": "dual", "theme": "bronze",
        "tag": "Sleep Timer", "headline": "Stops right after the current piece finishes",
        "icons": (),
        "desk": ("desk_timer_en", 1.20, 6.50), "and": ("and_timer_en", 0.20, 4.20),
    },
    # ── Bilibili Zone (07-10) ────────────────────────────────────────────────
    {
        "start": 61.00, "end": 70.80, "kind": "dual", "theme": "charcoal",
        "tag": "Followed Updates", "tag_icon": "bilibili", "headline": "Only music updates from artists you follow",
        "icons": ("bilibili",),
        "desk": ("desk_feed_multi_en", 0.60, 7.20), "and": ("and_feed_multi_en", 0.60, 8.00),
    },
    {
        "start": 70.80, "end": 82.40, "kind": "dual", "theme": "charcoal",
        "tag": "Recommended", "tag_icon": "bilibili", "headline": "Bilibili recommendations, music only",
        "icons": ("bilibili",),
        "desk": ("desk_radar_en", 0.60, 6.20), "and": ("and_radar_en", 0.60, 8.00),
    },
    {
        "start": 82.40, "end": 92.40, "kind": "dual", "theme": "charcoal",
        "tag": "Multi-Part Picker", "tag_icon": "bilibili", "headline": "Pick just the movements you want",
        "icons": ("bilibili",), "chip": "Long-press cover on mobile",
        "desk": ("desk_multip_en", 1.80, 8.50), "and": ("and_multip_en", 1.00, 7.20),
    },
    {
        "start": 92.40, "end": 100.88, "kind": "dual", "theme": "bronze",
        "tag": "Chapter Jump", "tag_icon": "bilibili", "headline": "Jump by chapter or comment timestamps",
        "icons": ("bilibili",),
        "desk": ("desk_chapters_en", 0.80, 6.20), "and": ("and_chapters_en", 0.0, 4.80),
        "callouts": (
            {"rect": ("and", 0.145, 0.742, 0.435, 0.876), "label": "Tappable timestamps", "side": "left", "start": 4.00, "hold": 2.2},
            {"rect": ("desk", 0.495, 0.190, 0.600, 0.292), "label": "", "side": "top", "start": 4.00, "hold": 2.2},
        ),
    },
    # ── Cross-Device (11-12) ─────────────────────────────────────────────────
    {
        "start": 100.88, "end": 111.20, "kind": "dual", "theme": "charcoal",
        "tag": "Continue Listening", "headline": "Start on phone, pick up on PC in one click",
        "icons": (),
        "desk": ("desk_handoff_en", 0.80, 5.20), "and": ("and_hero_en.png", 0.0, None),
    },
    {
        "start": 111.20, "end": 120.80, "kind": "dual", "theme": "charcoal",
        "tag": "Account Sync", "headline": "Bring your platform logins to every device",
        "icons": ("bilibili", "netease", "qq", "youtube"),
        "desk": ("desk_binding_en", 1.80, 6.00), "and": ("and_mov_account_en", 0.40, 4.60),
    },
    # 13 · Performance Benchmark
    {
        "start": 120.80, "end": 131.60, "kind": "perf", "theme": "charcoal",
        "tag": "Benchmarks", "headline": "~37% less battery per hour, screen off",
    },
    # 14 · Roadmap
    {
        "start": 131.60, "end": 140.20, "kind": "roadmap", "theme": "bronze",
        "tag": "Roadmap", "headline": "Thank you for listening & supporting Mov.",
    },
    # 15 · Closing Brand Card
    {
        "start": 140.20, "end": 147.60, "kind": "outro", "theme": "charcoal",
    },
]

# Graceful fallback mapping if an optional English clip isn't captured yet
FALLBACK_MEDIA = {
    "desk_hero_en.png": "desk_hero_d.png",
    "and_hero_en.png": "and_hero_d.png",
    "desk_queue_en": "desk_queue_d",
    "and_queue_en": "and_queue_grouped",
    "desk_search_agg_en": "desk_search_agg_d",
    "and_search_agg_en": "and_search_agg_d",
    "desk_smart_en": "desk_smart",
    "and_smart_en": "and_smart_overview",
    "desk_work_detail_en": "desk_work_detail_c",
    "and_work_detail_en": "and_work_detail",
    "desk_stats_en": "desk_stats_d",
    "and_stats_en": "and_stats_d",
    "desk_timer_en": "desk_timer_c",
    "and_timer_en": "and_timer_hd",
    "desk_feed_multi_en": "desk_feed_multi_d",
    "and_feed_multi_en": "and_feed_multi_d",
    "desk_radar_en": "desk_radar_d",
    "and_radar_en": "and_radar_d",
    "desk_multip_en": "desk_multip_c",
    "and_multip_en": "and_multip_select",
    "desk_chapters_en": "desk_chapters_d",
    "and_chapters_en": "and_chapters_hd",
    "desk_handoff_en": "desk_handoff_d",
    "desk_binding_en": "desk_binding_d",
    "and_mov_account_en": "and_mov_account_d",
}


def resolve_media(name: str) -> Path:
    if name in MEDIA:
        return MEDIA[name]
    fb = FALLBACK_MEDIA.get(name)
    if fb and fb in MEDIA:
        print(f"[fallback] {name} -> {fb}", flush=True)
        return MEDIA[fb]
    raise KeyError(f"Missing media asset: {name}")


def grab_frame(spec, t: float, crop=None) -> np.ndarray:
    name = spec[0]
    p = resolve_media(name)
    if p.suffix.lower() in (".png", ".webp", ".jpg", ".jpeg"):
        arr = cv2.imread(str(p))
    else:
        with av.open(str(p)) as c:
            vs = c.streams.video[0]
            dur = float(vs.duration * vs.time_base) if vs.duration else 10.0
            ts = max(0.0, min(t, max(0.0, dur - 0.05)))
            c.seek(int(ts / vs.time_base), stream=vs)
            arr = None
            for f in c.decode(vs):
                ft = float(f.pts * vs.time_base) if f.pts is not None else ts
                if ft >= ts - 0.02:
                    arr = f.to_ndarray(format="bgr24")
                    break
            if arr is None:
                arr = np.zeros((VH_FALLBACK, VW_FALLBACK, 3), np.uint8)
    if crop is not None:
        x, y, w, h = crop
        arr = arr[y : y + h, x : x + w]
    return arr


VW_FALLBACK, VH_FALLBACK = 1280, 720


def stream_spec(spec, n: int, crop=None):
    name, start_s, end_s = spec
    p = resolve_media(name)
    if p.suffix.lower() in (".png", ".webp", ".jpg", ".jpeg"):
        im = grab_frame(spec, 0.0, crop)
        for _ in range(n):
            yield im
        return

    with av.open(str(p)) as c:
        vs = c.streams.video[0]
        tb = float(vs.time_base)
        if start_s > 0.05:
            c.seek(int(start_s / tb), stream=vs)
        frames: list[tuple[float, np.ndarray]] = []
        for f in c.decode(vs):
            ft = float(f.pts * tb) if f.pts is not None else 0.0
            if ft < start_s - 0.02:
                continue
            if end_s is not None and ft > end_s + 0.05:
                break
            arr = f.to_ndarray(format="bgr24")
            if crop is not None:
                x, y, w, h = crop
                arr = arr[y : y + h, x : x + w]
            frames.append((ft, arr))
        if not frames:
            im = grab_frame(spec, start_s, crop)
            for _ in range(n):
                yield im
            return
        t0 = frames[0][0]
        t_end = frames[-1][0]
        clip_dur = max(0.01, t_end - t0)
        idx = 0
        cached = frames[0][1]
        for j in range(n):
            want = t0 + min(j / FPS, clip_dur)
            while idx + 1 < len(frames) and frames[idx + 1][0] <= want:
                idx += 1
                cached = frames[idx][1]
            yield cached


@lru_cache(4)
def hero_static_sprite() -> np.ndarray:
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    lg = mov_logo(124)
    im.paste(lg, (64, 38), lg)
    d.text((216, 100), "Mov.", font=font(GB, 86), fill=INK, anchor="lm")
    fv = font(ROMAN, 26)
    vb = d.textbbox((0, 0), APP_VERSION, font=fv)
    vw = vb[2] - vb[0] + 30
    vx0 = 456
    d.rounded_rectangle((vx0, 78, vx0 + vw, 122), radius=22, fill=(44, 35, 27, 240), outline=(240, 186, 120, 145), width=2)
    d.text((vx0 + vw // 2, 100), APP_VERSION, font=fv, fill=GOLD, anchor="mm")

    div_x = vx0 + vw + 30
    d.line((div_x, 56, div_x, 144), fill=GOLD, width=2)
    d.text((div_x + 32, 76), "A Music Player for Classical Listeners", font=font(GB, 44), fill=INK, anchor="lm")
    d.text((div_x + 34, 134), "Unified playlists  ·  Cross-device sync", font=font(SANS, 26), fill=GOLD, anchor="lm")
    ps, gap, rx1, cy = 52, 12, W - 64, 100
    for idx, k in enumerate(reversed(("local", "bilibili", "netease", "qq", "youtube", "more"))):
        bx1 = rx1 - idx * (ps + gap)
        bx0 = bx1 - ps
        d.rounded_rectangle((bx0, cy - ps // 2, bx1, cy + ps // 2), radius=14, fill=(38, 31, 25, 240), outline=(104, 86, 66, 220), width=2)
        ic_name = f"{k}_dark" if k == "local" else ("more_gold" if k == "more" else k)
        ic = load_icon(ic_name, 32)
        im.paste(ic, (bx0 + (ps - 32) // 2, cy - 16), ic)
    return pil_to_bgra(im)


@lru_cache(2)
def perf_plate() -> np.ndarray:
    c = make_bg("charcoal").copy()
    blit_bgra(c, header_sprite("Benchmarks", "~37% less battery per hour, screen off", right_chip="Same Android phone"), 0, 0)
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    for x, t, col, fn in [(140, "Metric", INK, BOLD), (760, f"Mov. {APP_VERSION}", GOLD, GB), (1300, "Bilibili App", INK, BOLD)]:
        d.text((x, 228), t, font=font(fn, 36), fill=col, anchor="lm")
    rows = [
        ("battery", "Screen-off playback", "78.9 mAh/h", "124.5 mAh/h"),
        ("bolt", "Cold start", "315 ms", "856 ms"),
        ("memory", "Background playback RAM", "205 MB", "1,130 MB"),
        ("shield", "Idle background RAM", "97.5 MB", "744.2 MB"),
    ]
    for j, (ic_k, lbl, m_val, b_val) in enumerate(rows):
        yy = 340 + j * 144
        d.rounded_rectangle((100, yy - 54, 1820, yy + 68), radius=22, fill=(36, 29, 23, 215), outline=(232, 184, 108, 65), width=2)
        d.ellipse((136, yy - 24, 192, yy + 32), fill=BADGE_BG)
        ic = load_icon(ic_k, 30)
        ov.paste(ic, (149, yy - 11), ic)
        d.text((220, yy + 4), lbl, font=font(SANS, 32), fill=INK, anchor="lm")
        d.text((760, yy - 12), m_val, font=font(ROMAN, 38), fill=GOLD, anchor="lm")
        d.text((1300, yy - 12), b_val, font=font(ROMAN, 38), fill=SOFT, anchor="lm")
    d.text((104, 988), "Measured on the same Android phone (cold start & idle RAM re-tested on the latest build).", font=font(SANS, 24), fill=DIM_INK, anchor="lm")
    blit_bgra(c, pil_to_bgra(ov), 0, 0)
    return c


@lru_cache(2)
def roadmap_cards_bgra() -> list[tuple[np.ndarray, int, int]]:
    items = [
        ("macos_gold", "macOS Client", "Native Mac app", "Planned on the roadmap"),
        ("community_gold", "Community Stats", "Discover great recordings", "Powered by anonymous stats"),
        ("pr_gold", "Open Source", "More sources & features", "Issues & PRs welcome on GitHub"),
    ]
    out = []
    cw, ch, gap = 532, 476, 48
    x0 = (W - (3 * cw + 2 * gap)) // 2
    y0 = 330
    for idx, (ic_k, title, l1, l2) in enumerate(items):
        ov = Image.new("RGBA", (cw + 24, ch + 24), (0, 0, 0, 0))
        d = ImageDraw.Draw(ov)
        d.rounded_rectangle((12, 16, 12 + cw, 16 + ch), radius=26, fill=(0, 0, 0, 110))
        ov = ov.filter(ImageFilter.GaussianBlur(radius=6))
        d = ImageDraw.Draw(ov)
        d.rounded_rectangle((12, 12, 12 + cw, 12 + ch), radius=26, fill=CARD_BG, outline=CARD_BORDER, width=2)
        d.rounded_rectangle((56, 56, 146, 146), radius=22, fill=(52, 40, 30, 255), outline=(140, 108, 74, 190), width=2)
        ic = load_icon(ic_k, 54)
        ov.paste(ic, (74, 74), ic)
        d.text((56, 214), title, font=font(BOLD, 38), fill=INK, anchor="lm")
        d.line((56, 266, 126, 266), fill=GOLD, width=3)
        d.text((56, 332), l1, font=font(SANS, 30), fill=GOLD, anchor="lm")
        d.text((56, 396), l2, font=font(SANS, 25), fill=SOFT, anchor="lm")
        out.append((pil_to_bgra(ov), x0 + idx * (cw + gap) - 12, y0 - 12))
    return out


@lru_cache(2)
def outro_plate() -> np.ndarray:
    c = make_bg("charcoal").copy()
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    lg = mov_logo(228)
    ov.paste(lg, (612, 174), lg)
    d.text((892, 280), "Mov.", font=font(GB, 152), fill=INK, anchor="lm")
    d.text((W // 2, 488), f"{APP_VERSION}  ·  Free  ·  No Ads  ·  Open Source", font=font(SANS, 36), fill=GOLD, anchor="mm")
    ic_and = load_icon("android_soft", 34)
    ic_win = load_icon("windows_soft", 30)
    ov.paste(ic_and, (W // 2 - 74, 549), ic_and)
    d.text((W // 2, 566), "/", font=font(ROMAN, 34), fill=DIM_INK, anchor="mm")
    ov.paste(ic_win, (W // 2 + 42, 551), ic_win)
    pill_y = 696
    d.rounded_rectangle((280, pill_y - 46, 882, pill_y + 46), radius=24, fill=CARD_BG, outline=CARD_BORDER, width=2)
    ic_w = load_icon("globe_gold", 36)
    ov.paste(ic_w, (320, pill_y - 18), ic_w)
    d.text((374, pill_y), "mov-download.pages.dev/en", font=font(ROMAN, 34), fill=GOLD, anchor="lm")
    d.rounded_rectangle((918, pill_y - 46, 1640, pill_y + 46), radius=24, fill=CARD_BG, outline=CARD_BORDER, width=2)
    ic_g = load_icon("github_dark", 42)
    ov.paste(ic_g, (960, pill_y - 21), ic_g)
    d.text((1018, pill_y), "github.com/restinnotes/Mov", font=font(ROMAN, 34), fill=INK, anchor="lm")
    d.text((W // 2, 956), "J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II — Dinu Lipatti (1950)", font=font(SANS, 23), fill=DIM_INK, anchor="mm")
    blit_bgra(c, pil_to_bgra(ov), 0, 0)
    return c


def scene_base_plate(sc: dict) -> np.ndarray | None:
    kind = sc["kind"]
    if kind == "hero_dual":
        c = make_bg("charcoal").copy()
        for dst, rad in ((DESK_RECT, 18), (AND_RECT, 30)):
            x, y, w, h = dst
            sh_bgra, bz_bgra = shadow_bezel_cache(w, h, rad)
            blit_bgra(c, sh_bgra, x - 32, y - 32)
            blit_bgra(c, bz_bgra, x - 4, y - 4)
        blit_bgra(c, hero_static_sprite(), 0, 0)
        blit_bgra(c, *label_sprite("Windows", DESK_RECT[0] + DESK_RECT[2] // 2, 1004))
        blit_bgra(c, *label_sprite("Android", AND_RECT[0] + AND_RECT[2] // 2, 1004))
        return c
    if kind == "dual":
        c = make_bg(sc["theme"]).copy()
        for dst, rad in ((DESK_RECT, 16), (AND_RECT, 30)):
            x, y, w, h = dst
            sh_bgra, bz_bgra = shadow_bezel_cache(w, h, rad)
            blit_bgra(c, sh_bgra, x - 32, y - 32)
            blit_bgra(c, bz_bgra, x - 4, y - 4)
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], sc.get("tag_icon", ""), sc.get("icons", ()), sc.get("chip", "")), 0, 0)
        blit_bgra(c, *label_sprite("Windows", DESK_RECT[0] + DESK_RECT[2] // 2, 1004))
        blit_bgra(c, *label_sprite("Android", AND_RECT[0] + AND_RECT[2] // 2, 1004))
        return c
    return None


def compose_scene(sc: dict, fd, fa, t_sec: float, frame_i: int, force_callouts: bool = False, base_plate: np.ndarray | None = None) -> np.ndarray:
    kind = sc["kind"]
    if kind == "hero_dual":
        c = base_plate.copy() if base_plate is not None else scene_base_plate(sc)
        place_frame(c, fd, DESK_RECT, 18, draw_chrome=False)
        place_frame(c, fa, AND_RECT, 30, draw_chrome=False)
        return c

    if kind == "dual":
        c = base_plate.copy() if base_plate is not None else scene_base_plate(sc)
        place_frame(c, fd, DESK_RECT, 16, draw_chrome=False)
        place_frame(c, fa, AND_RECT, 30, draw_chrome=False)
        for co in sc.get("callouts", ()):
            a = 1.0 if force_callouts else brief_alpha(t_sec, co["start"], co.get("hold", 2.0))
            if a > 0.005:
                which, *coords = co["rect"]
                rect = pd_rect(*coords) if which == "desk" else pa_rect(*coords)
                blit_bgra(c, *callout_box_sprite(rect, co.get("label", ""), co.get("side", "top")), alpha=a)
        return c

    if kind == "perf":
        c = perf_plate().copy()
        for j, ratio in enumerate((78.9 / 124.5, 315 / 856, 205 / 1130, 97.5 / 744.2)):
            t = ease((frame_i - 18 - j * 64) / 56)
            yy = 374 + j * 144
            for x, r, col in ((760, ratio, (120, 186, 240)), (1300, 1.0, (176, 188, 199))):
                if t > 0.01:
                    cv2.line(c, (x, yy), (x + round(420 * t * r), yy), col, 10, cv2.LINE_AA)
        return c

    if kind == "roadmap":
        c = make_bg("bronze").copy()
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], right_chip="Where we are heading next"), 0, 0)
        for idx, (sp_bgra, x, y) in enumerate(roadmap_cards_bgra()):
            blit_bgra(c, sp_bgra, x, y, alpha=ease((frame_i - 12 - idx * 36) / 34))
        return c

    return outro_plate().copy()


def build_gallery():
    thumbs = []
    for i, sc in enumerate(SCENES):
        kind = sc["kind"]
        fd = grab_frame(sc["desk"], sc["desk"][2] if sc["desk"][2] is not None else sc["desk"][1]) if "desk" in sc else None
        fa = grab_frame(sc["and"], sc["and"][2] if sc["and"][2] is not None else sc["and"][1], AND_CROP) if "and" in sc else None
        fr = compose_scene(sc, fd, fa, 5.0, 320, force_callouts=True)
        if i == 0:
            cv2.imwrite(str(WORK / "cover_en.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 94])
        if sc.get("callouts"):
            cv2.imwrite(str(WORK / f"scene_{i:02d}_callout.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 93])
        thumbs.append(cv2.resize(fr, (480, 270), interpolation=cv2.INTER_AREA))
        print(f"{i:02d} {sc['start']:6.2f}-{sc['end']:6.2f}s  {kind:9s}  {sc.get('tag') or ''}  {sc.get('headline') or 'Hero/Outro'}", flush=True)
    grid = np.vstack([np.hstack(thumbs[j : j + 4]) for j in range(0, len(thumbs), 4)])
    out_img = WORK / "gallery_en.jpg"
    cv2.imwrite(str(out_img), grid, [cv2.IMWRITE_JPEG_QUALITY, 92])
    print("Saved ->", out_img, flush=True)


def ensure_audio():
    if AUDIO.exists():
        return
    AUDIO.parent.mkdir(parents=True, exist_ok=True)
    sp.run(["ffmpeg", "-v", "error", "-y", "-ss", "2.40", "-i", str(AUDIO_SRC),
            "-af", "loudnorm=I=-16:TP=-1.5:LRA=14:linear=true", "-ar", "48000", "-ac", "2", str(AUDIO)], check=True)


def render_full():
    ensure_audio()
    total_target = round(SCENES[-1]["end"] * FPS)
    dur_s = f"{total_target / FPS:.2f}"
    raw_mp4 = WORK / "lipatti_en_picture.mp4"
    af = f"afade=t=in:st=0:d=0.25,afade=t=out:st={total_target / FPS - 2.0:.2f}:d=2.0"
    cmd = [
        "ffmpeg", "-v", "error", "-y",
        "-f", "rawvideo", "-pix_fmt", "yuv420p", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-i", str(AUDIO),
        "-map", "0:v:0", "-map", "1:a:0", "-map_metadata", "-1",
        "-c:v", "libx264", "-preset", "medium", "-crf", "17", "-pix_fmt", "yuv420p", "-g", "120",
        "-af", af, "-c:a", "aac", "-b:a", "256k",
        "-t", dur_s, "-movflags", "+faststart",
        str(raw_mp4),
    ]
    enc = sp.Popen(cmd, stdin=sp.PIPE)
    total = 0
    prev_end = None
    last_data = None
    last_fr = None

    for i, sc in enumerate(SCENES):
        import gc
        n = round(sc["end"] * FPS) - round(sc["start"] * FPS)
        fade = 22 if sc["kind"] != "outro" else 42
        base_plate = scene_base_plate(sc)
        gd = stream_spec(sc["desk"], n) if "desk" in sc else None
        ga = stream_spec(sc["and"], n, AND_CROP) if "and" in sc else None
        has_callouts = bool(sc.get("callouts"))
        prev_src = (None, None)

        for j in range(n):
            fd = next(gd) if gd else None
            fa = next(ga) if ga else None
            t = j / FPS
            same_src = (fd is prev_src[0] and fa is prev_src[1])
            callout_active = has_callouts and any(brief_alpha(t, co["start"], co.get("hold", 2.0)) > 0.005 for co in sc["callouts"])
            callout_was_active = has_callouts and j > 0 and any(brief_alpha((j - 1) / FPS, co["start"], co.get("hold", 2.0)) > 0.005 for co in sc["callouts"])
            if same_src and not callout_active and not callout_was_active and sc["kind"] in ("dual", "hero_dual", "outro") and last_fr is not None and j > fade:
                fr = last_fr
            else:
                fr = compose_scene(sc, fd, fa, t, j, base_plate=base_plate)
            prev_src = (fd, fa)
            if i == 0 and j == 30:
                cv2.imwrite(str(OUT / "Mov-Overview-Lipatti-EN-Cover.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 95])
            out_f = fr
            if prev_end is not None and j < fade:
                w = ease((j + 1) / fade)
                out_f = cv2.addWeighted(prev_end, 1.0 - w, fr, w, 0)
            if total >= total_target - 60:
                out_f = cv2.convertScaleAbs(out_f, alpha=ease((total_target - 1 - total) / 60))
            if out_f is not last_fr:
                last_data = cv2.cvtColor(out_f, cv2.COLOR_BGR2YUV_I420)
                last_fr = out_f
            enc.stdin.write(last_data.data)
            total += 1
        prev_end = last_fr
        del base_plate, gd, ga
        gc.collect()
        assert total == round(sc["end"] * FPS), f"scene {i}: {total} != {round(sc['end'] * FPS)}"
        print(f"scene {i:02d}/{len(SCENES)-1}: {total} frames ({total/FPS:.2f}s)", flush=True)
    enc.stdin.close()
    assert enc.wait() == 0, "ffmpeg encode failed"

    chapters = [
        (0.0, "Mov. 0.2.0 — A Music Player for Classical Listeners"),
        (7.20, "Unified Queue"),
        (16.80, "Aggregate Search"),
        (25.40, "Smart Lists"),
        (34.70, "Browse by Work"),
        (44.20, "Listening Stats"),
        (53.60, "Sleep Timer"),
        (61.00, "Bilibili Zone"),
        (100.88, "Continue Listening & Account Sync"),
        (120.80, "Benchmarks"),
        (131.60, "Roadmap"),
        (140.20, "Mov. & GitHub"),
    ]
    meta = ";FFMETADATA1\n"
    for i, (t, s) in enumerate(chapters):
        end = chapters[i + 1][0] if i + 1 < len(chapters) else SCENES[-1]["end"]
        meta += f"[CHAPTER]\nTIMEBASE=1/1000\nSTART={round(t * 1000)}\nEND={round(end * 1000)}\ntitle={s}\n"
    chap_file = WORK / "chapters_en.txt"
    chap_file.write_text(meta, encoding="utf-8")

    final_mp4 = OUT / "Mov-Overview-Lipatti-EN.mp4"
    sp.run([
        "ffmpeg", "-v", "error", "-y", "-i", str(raw_mp4), "-i", str(chap_file),
        "-map", "0:v:0", "-map", "0:a:0", "-map_metadata:g", "1:g", "-map_chapters", "1",
        "-c", "copy", "-movflags", "+faststart",
        "-metadata", f"title=Mov. {APP_VERSION} — A Music Player for Classical Listeners",
        "-metadata", "comment=J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II | Piano: Dinu Lipatti (1950 Geneva)",
        str(final_mp4),
    ], check=True)

    web_mp4 = WEB_OUT / "mov-overview-en.mp4"
    sp.run([
        "ffmpeg", "-v", "error", "-y", "-i", str(final_mp4),
        "-vf", "fps=30", "-c:v", "libx264", "-preset", "medium",
        "-b:v", "960k", "-maxrate", "1400k", "-bufsize", "2800k",
        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k",
        "-movflags", "+faststart", str(web_mp4),
    ], check=True)

    cover_jpg = OUT / "Mov-Overview-Lipatti-EN-Cover.jpg"
    Image.open(cover_jpg).convert("RGB").save(WEB_OUT / "cover-en.webp", "WEBP", quality=88, method=6)

    sp.run([
        "ffmpeg", "-v", "error", "-xerror", "-i", str(final_mp4),
        "-map", "0:v:0", "-vf", "fps=1/3,scale=320:180,tile=5x10",
        "-frames:v", "1", "-q:v", "2", "-y", str(WORK / "check_en.jpg"),
        "-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-",
    ], check=True)
    print(f"MASTER: {final_mp4} ({final_mp4.stat().st_size / 1048576:.2f} MiB)", flush=True)
    print(f"WEB:    {web_mp4} ({web_mp4.stat().st_size / 1048576:.2f} MiB)", flush=True)


if __name__ == "__main__":
    if "preview" in sys.argv:
        build_gallery()
    else:
        render_full()
