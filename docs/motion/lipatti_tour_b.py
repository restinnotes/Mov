"""Mov. Overview Promo — Scheme B Full Film (Lipatti BWV 825 V. Menuet I & II, 147.60s, 1920x1080 @ 60fps).

Unified warm-dark editorial annotation language:
  - Always-on compact floating header (Mov. | tag + crisp headline) + consistent dark-warm icon cards
    (NEVER flashing dark <-> white!) so every scene is readable from frame 1.
  - Tightly trimmed 1.0x natural motion (skipping dead waits/spinners), followed by a gentle warm-amber
    spotlight cutout + thin amber connector lines fading in ONLY once the controls are stationary.
  - Dual-platform side-by-side (modest Windows + prominent Android) for all shared core features.
  - Exact same 16-scene Lipatti BWV 825 musical timeline, chapters, and core copy.
  - Fast local-ROI OpenCV BGRA blitting + cached shadow/spotlight/sprite layers + still-frame reuse.

Usage:
  python docs/motion/lipatti_tour_b.py preview   # render 16-scene contact sheet in ~5s for visual QA
  python docs/motion/lipatti_tour_b.py           # render 60fps master MP4, cover, web <25 MiB MP4 & QA sheet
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
V6_AND = TMP / "promo_v6_raw" / "android"
V5_AND = TMP / "promo_v5_raw" / "android"
V5_DESK = TMP / "promo_v5_raw" / "desktop"
V4_AND = TMP / "promo_v4_raw" / "android"
V3_DESK = TMP / "promo_v3_raw" / "desktop"
V3_AND = TMP / "promo_v3_raw" / "android"
WORK = TMP / "lipatti_promo_b"
WORK.mkdir(parents=True, exist_ok=True)
OUT = REPO / "dist" / "mov-feature-tour"
OUT.mkdir(parents=True, exist_ok=True)
WEB_OUT = REPO / "website" / "assets"
ICON_DIR = TMP / "scheme_b_icons"
BRAND_ICON_DIR = TMP / "lipatti_promo" / "icons"

AUDIO = TMP / "lipatti_promo" / "lipatti_l049_m05_norm.wav"
AUDIO_SRC = Path(r"D:\music-video-pipeline\lipatti_complete_works\tracks\PH17011\L049-m05.flac")

cv2.setNumThreads(4)
W, H, FPS = 1920, 1080, 60
FONT_DIR = Path("C:/Windows/Fonts")
CN = "msyh.ttc"
BOLD = "msyhbd.ttc"
ROMAN = "georgia.ttf"
GB = "georgiab.ttf"
SERIF_CN = "STZHONGS.TTF"

# Native Mov. Warm Charcoal & Amber Palette (consistent dark-warm cards — zero flashing!)
GOLD = "#f0ba78"
INK = "#f5efe6"
SOFT = "#c9bfb3"
DIM_INK = "#9d9082"
RING_RGB = (232, 184, 108)
CARD_BG = (38, 31, 25, 240)
CARD_BORDER = (232, 184, 108, 128)
BADGE_BG = (214, 146, 62, 245)

AND_CROP = (0, 132, 1280, 2580)
DESK_RECT = (48, 224, 944, 590)     # modest 16:10 Windows
AND_RECT = (1428, 120, 442, 890)    # prominent tall Android (436px center gutter!)
PHONE_MAIN = (156, 138, 434, 874)   # generous single-phone showcase

MEDIA: dict[str, Path] = {}
for folder in (V6_AND, V5_AND, V5_DESK, V4_AND, V3_DESK, V3_AND):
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
    a = sub[:, :, 3:4].astype(np.float32) * (alpha / 255.0)
    reg = dst[y0:y1, x0:x1]
    reg[:] = (sub[:, :, :3].astype(np.float32) * a + reg.astype(np.float32) * (1.0 - a)).astype(np.uint8)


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
def rounded_mask(w: int, h: int, r: int) -> np.ndarray:
    mask = np.zeros((h, w), np.uint8)
    cv2.rectangle(mask, (0, r), (w - 1, h - r - 1), 255, -1)
    cv2.rectangle(mask, (r, 0), (w - r - 1, h - 1), 255, -1)
    for xx in (r, w - r - 1):
        for yy in (r, h - r - 1):
            cv2.circle(mask, (xx, yy), r, 255, -1, cv2.LINE_AA)
    return mask[:, :, None].astype(np.float32) / 255.0


@lru_cache(24)
def shadow_bezel_cache(w: int, h: int, radius: int):
    sh = Image.new("RGBA", (w + 64, h + 64), (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle((32, 36, 32 + w, 36 + h), radius=radius + 2, fill=(0, 0, 0, 160))
    sh = sh.filter(ImageFilter.GaussianBlur(radius=16))
    bz = Image.new("RGBA", (w + 8, h + 8), (0, 0, 0, 0))
    ImageDraw.Draw(bz).rounded_rectangle((0, 0, w + 7, h + 7), radius=radius + 4, fill=(76, 62, 50, 255), outline=(240, 186, 120, 82), width=2)
    return pil_to_bgra(sh), pil_to_bgra(bz)


@lru_cache(48)
def spotlight_masks(w: int, h: int, spots_key: tuple):
    cut = Image.new("L", (w, h), 255)
    md = ImageDraw.Draw(cut)
    for x0, y0, x1, y1, rad in spots_key:
        md.rounded_rectangle((int(x0 * w), int(y0 * h), int(x1 * w), int(y1 * h)), radius=rad, fill=0)
    cut_arr = (np.asarray(cut.filter(ImageFilter.GaussianBlur(radius=2.2)), dtype=np.float32) / 255.0)[:, :, None]

    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ring = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    gd, rd = ImageDraw.Draw(glow), ImageDraw.Draw(ring)
    for x0, y0, x1, y1, rad in spots_key:
        rect = (int(x0 * w), int(y0 * h), int(x1 * w), int(y1 * h))
        gd.rounded_rectangle(rect, radius=rad, outline=(*RING_RGB, 90), width=12)
        rd.rounded_rectangle(rect, radius=rad, outline=(*RING_RGB, 245), width=3)
    bgra = pil_to_bgra(Image.alpha_composite(glow.filter(ImageFilter.GaussianBlur(radius=6)), ring))
    return cut_arr, bgra[:, :, 3:4].astype(np.float32) / 255.0, bgra[:, :, :3].astype(np.float32)


def place_frame(canvas: np.ndarray, frame_bgr: np.ndarray, dst: tuple[int, int, int, int], radius: int, spots: tuple = (), dim_alpha: float = 0.0) -> None:
    x, y, w, h = dst
    sh_bgra, bz_bgra = shadow_bezel_cache(w, h, radius)
    blit_bgra(canvas, sh_bgra, x - 32, y - 32)
    blit_bgra(canvas, bz_bgra, x - 4, y - 4)
    ph, pw = frame_bgr.shape[:2]
    pic = cv2.resize(frame_bgr, (w, h), interpolation=cv2.INTER_AREA if pw > w else cv2.INTER_CUBIC)
    if spots and dim_alpha > 0.01:
        cut_a, ring_a, ring_bgr = spotlight_masks(w, h, spots)
        pf = pic.astype(np.float32)
        da = cut_a * (dim_alpha / 255.0)
        pf = pf * (1.0 - da) + np.float32((8.0, 10.0, 12.0)) * da
        ra = ring_a * min(1.0, dim_alpha / 90.0)
        pf = pf * (1.0 - ra) + ring_bgr * ra
        pic = np.clip(pf, 0, 255).astype(np.uint8)
    mask = rounded_mask(w, h, radius)
    reg = canvas[y : y + h, x : x + w]
    reg[:] = (pic.astype(np.float32) * mask + reg.astype(np.float32) * (1.0 - mask)).astype(np.uint8)


@lru_cache(32)
def header_sprite(tag: str, headline: str, right_icons: tuple = (), right_chip: str = "") -> np.ndarray:
    ov = Image.new("RGBA", (W, 114), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    ft_b, ft_t, ft_h = font(GB, 34), font(CN, 27), font(BOLD, 38)
    b1 = d.textbbox((0, 0), "Mov.", font=ft_b)
    b2 = d.textbbox((0, 0), tag, font=ft_t)
    pill_w = 26 + (b1[2] - b1[0]) + 18 + 2 + 18 + (b2[2] - b2[0]) + 28
    x0, y0, hp = 48, 26, 62
    cy = y0 + hp // 2
    d.rounded_rectangle((x0, y0, x0 + pill_w, y0 + hp), radius=31, fill=(32, 26, 21, 235), outline=(240, 186, 120, 115), width=2)
    cx = x0 + 26
    d.text((cx, cy), "Mov.", font=ft_b, fill=INK, anchor="lm")
    cx += (b1[2] - b1[0]) + 18
    d.line((cx, cy - 14, cx, cy + 14), fill=(240, 186, 120, 200), width=2)
    cx += 18
    d.text((cx, cy + 1), tag, font=ft_t, fill=GOLD, anchor="lm")
    d.text((x0 + pill_w + 28, cy + 1), headline, font=ft_h, fill=INK, anchor="lm")

    rx1 = W - 48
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
        rx1 -= len(right_icons) * (ps + gap) + 4
    if right_chip:
        fc = font(CN, 24)
        bc = d.textbbox((0, 0), right_chip, font=fc)
        cw = (bc[2] - bc[0]) + 46
        rx0 = rx1 - cw
        d.rounded_rectangle((rx0, y0 + 5, rx1, y0 + hp - 5), radius=26, fill=(32, 26, 21, 225), outline=(240, 186, 120, 82), width=2)
        d.text(((rx0 + rx1) // 2, cy + 1), right_chip, font=fc, fill=SOFT, anchor="mm")
    return pil_to_bgra(ov)


def card_geometry(title: str, sub: str, pos: tuple[int, int], icon: str | None, align: str = "center"):
    ft, fs = font(BOLD, 32), font(CN, 23)
    dummy = ImageDraw.Draw(Image.new("RGBA", (8, 8)))
    bt = dummy.textbbox((0, 0), title, font=ft)
    tw, th = bt[2] - bt[0], bt[3] - bt[1]
    bs = dummy.textbbox((0, 0), sub, font=fs) if sub else (0, 0, 0, 0)
    sw, sh_t = (bs[2] - bs[0], bs[3] - bs[1]) if sub else (0, 0)
    badge_d, gap, pad_x, pad_y = (44, 16, 26, 17) if icon else (0, 0, 26, 17)
    pw = pad_x * 2 + badge_d + gap + max(tw, sw)
    ph = max(th + (8 + sh_t if sub else 0), badge_d) + pad_y * 2
    cx, cy = pos
    if align == "left":
        x0, y0 = cx, cy - ph // 2
    else:
        x0, y0 = cx - pw // 2, cy - ph // 2
    return x0, y0, x0 + pw, y0 + ph, pw, ph, bt, tw, th, bs, sw, sh_t, badge_d, gap, pad_x


@lru_cache(96)
def dark_card_sprite(title: str, sub: str, icon: str, pos: tuple[int, int], align: str = "center") -> tuple[np.ndarray, int, int]:
    """ONE consistent warm-dark card color throughout the entire scene (zero black <-> white flashing!)."""
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sh = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d, sd = ImageDraw.Draw(layer), ImageDraw.Draw(sh)
    x0, y0, x1, y1, pw, ph, bt, tw, th, bs, sw, sh_t, badge_d, gap, pad_x = card_geometry(title, sub, pos, icon, align)
    cy = (y0 + y1) // 2
    rad = 26
    sd.rounded_rectangle((x0, y0 + 8, x1, y1 + 8), radius=rad, fill=(0, 0, 0, 128))
    sh = sh.filter(ImageFilter.GaussianBlur(radius=9))
    d.rounded_rectangle((x0, y0, x1, y1), radius=rad, fill=CARD_BG, outline=CARD_BORDER, width=2)
    cur_x = x0 + pad_x
    by0 = cy - badge_d // 2
    d.ellipse((cur_x, by0, cur_x + badge_d, by0 + badge_d), fill=BADGE_BG)
    ic = load_icon(icon, 26)
    layer.paste(ic, (cur_x + (badge_d - 26) // 2, by0 + (badge_d - 26) // 2), ic)
    cur_x += badge_d + gap
    ft, fs = font(BOLD, 32), font(CN, 23)
    if sub:
        ty0 = cy - (th + 8 + sh_t) // 2
        d.text((cur_x - bt[0], ty0 - bt[1]), title, font=ft, fill=INK)
        d.text((cur_x - bs[0], ty0 + th + 8 - bs[1]), sub, font=fs, fill=SOFT)
    else:
        d.text((cur_x - bt[0], cy - th // 2 - bt[1]), title, font=ft, fill=INK)
    comb = Image.alpha_composite(sh, layer)
    bbox = comb.getbbox()
    return pil_to_bgra(comb.crop(bbox)), bbox[0], bbox[1]


@lru_cache(96)
def connector_sprite(title: str, sub: str, icon: str, pos: tuple[int, int], targets: tuple, align: str = "center") -> tuple[np.ndarray, int, int]:
    """Only the thin amber connector lines + anchor dots (drawn UNDER the constant warm-dark card!)."""
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    x0, y0, x1, y1, pw, ph, *_ = card_geometry(title, sub, pos, icon, align)
    pcx, pcy = (x0 + x1) // 2, (y0 + y1) // 2
    rad = 26
    for tx, ty in targets:
        dx, dy = tx - pcx, ty - pcy
        if abs(dx) / max(pw / 2, 1) > abs(dy) / max(ph / 2, 1):
            sx = x1 if dx > 0 else x0
            sy = int(max(y0 + rad * 0.45, min(y1 - rad * 0.45, ty)))
        else:
            sx = int(max(x0 + rad * 0.5, min(x1 - rad * 0.5, tx)))
            sy = y1 if dy > 0 else y0
        d.line((sx, sy, tx, ty), fill=(18, 14, 11, 200), width=7)
        d.line((sx, sy, tx, ty), fill=(*RING_RGB, 245), width=3)
        d.ellipse((tx - 10, ty - 10, tx + 10, ty + 10), fill=(18, 14, 11, 225))
        d.ellipse((tx - 6, ty - 6, tx + 6, ty + 6), fill=(*RING_RGB, 255))
    bbox = layer.getbbox()
    if not bbox:
        return np.zeros((1, 1, 4), np.uint8), 0, 0
    return pil_to_bgra(layer.crop(bbox)), bbox[0], bbox[1]


@lru_cache(8)
def label_sprite(text: str, x: int, y: int) -> tuple[np.ndarray, int, int]:
    ov = Image.new("RGBA", (220, 48), (0, 0, 0, 0))
    ImageDraw.Draw(ov).text((110, 24), text, font=font(ROMAN, 26), fill=GOLD, anchor="mm")
    return pil_to_bgra(ov), x - 110, y - 24


@lru_cache(4)
def chapters_diagram_sprite(cx0: int, cy0: int, cx1: int, cy1: int) -> tuple[np.ndarray, int, int]:
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    d.rounded_rectangle((cx0, cy0, cx1, cy1), radius=26, fill=CARD_BG, outline=CARD_BORDER, width=2)
    ic = load_icon("timeline_gold", 34)
    ov.paste(ic, (cx0 + 30, cy0 + 26), ic)
    d.text((cx0 + 78, cy0 + 44), "长录音 · 一键直达乐章", font=font(BOLD, 32), fill=INK, anchor="lm")
    bar_x0, bar_x1, bar_y = cx0 + 44, cx1 - 44, cy0 + 132
    d.rounded_rectangle((bar_x0, bar_y - 9, bar_x1, bar_y + 9), radius=9, fill=(78, 66, 56, 255))
    prog_x = int(bar_x0 + (bar_x1 - bar_x0) * 0.54)
    d.rounded_rectangle((bar_x0, bar_y - 9, prog_x, bar_y + 9), radius=9, fill=(116, 203, 218, 255))
    for t_str, mv, frac in [("0:00", "I.", 0.0), ("8:54", "II.", 0.37), ("13:02", "III.", 0.54), ("18:01", "IV.", 0.75)]:
        xx = int(bar_x0 + (bar_x1 - bar_x0) * frac)
        active = mv == "III."
        if frac > 0:
            d.line((xx, bar_y - 20, xx, bar_y + 20), fill=(245, 239, 230, 225) if active else (245, 239, 230, 125), width=4 if active else 2)
        col = GOLD if active else SOFT
        d.text((xx + 6 if frac == 0 else xx, bar_y + 48), mv, font=font(GB, 28), fill=col, anchor="lm" if frac == 0 else "mm")
        d.text((xx + 6 if frac == 0 else xx, bar_y + 84), t_str, font=font(ROMAN, 22), fill=col if active else DIM_INK, anchor="lm" if frac == 0 else "mm")
    d.rounded_rectangle((prog_x - 4, bar_y - 24, prog_x + 4, bar_y + 24), radius=4, fill=(245, 239, 230, 255))
    bbox = ov.getbbox()
    return pil_to_bgra(ov.crop(bbox)), bbox[0], bbox[1]


def pd(nx: float, ny: float) -> tuple[int, int]:
    x, y, w, h = DESK_RECT
    return (int(x + nx * w), int(y + ny * h))


def pa(nx: float, ny: float) -> tuple[int, int]:
    x, y, w, h = AND_RECT
    return (int(x + nx * w), int(y + ny * h))


def pm(nx: float, ny: float) -> tuple[int, int]:
    x, y, w, h = PHONE_MAIN
    return (int(x + nx * w), int(y + ny * h))


# ── Exact 16-scene timeline matching Lipatti BWV 825 (147.60s) ─────────────────
SCENES = [
    # 00 · Hero (0.00 - 7.20)
    {
        "start": 0.00, "end": 7.20, "kind": "hero_dual", "theme": "charcoal",
        "title": "古典乐迷的音乐播放器", "sub": "跨平台歌单 · 双端同步",
        "icons": ("local", "bilibili", "netease", "qq", "youtube", "more"),
        "desk": ("desk_hero", 1.20, 8.20), "and": ("and_hero.png", 0.0, None),
    },
    # 01 · Dual Unified Queue (7.20 - 16.80)
    {
        "start": 7.20, "end": 16.80, "kind": "dual", "theme": "charcoal",
        "tag": "统一队列", "headline": "不同平台，排进同一队列",
        "icons": ("local", "bilibili", "netease", "qq", "youtube", "more"), "chip": "",
        "desk": ("desk_queue_active", 3.50, 8.00), "and": ("and_queue_grouped", 1.50, 6.00),
        "spot_at": 4.65,
        "spots_d": ((0.468, 0.304, 0.924, 0.542, 12), (0.468, 0.556, 0.924, 0.728, 12)),
        "spots_a": ((0.025, 0.356, 0.975, 0.672, 14), (0.025, 0.682, 0.975, 0.974, 14)),
        "cards": [
            {"title": "分 P 自动折叠", "sub": "收起展开都很清爽", "icon": "layers", "pos": (1210, 412),
             "targets": (pd(0.924, 0.422), pa(0.025, 0.50))},
            {"title": "多平台混排队列", "sub": "本地与在线一起播", "icon": "list", "pos": (1210, 742),
             "targets": (pd(0.924, 0.655), pa(0.025, 0.83))},
        ],
    },
    # 02 · Android Multi-P Picker (16.80 - 25.40)
    {
        "start": 16.80, "end": 25.40, "kind": "phone", "theme": "charcoal",
        "tag": "多 P 选集", "headline": "一条合集，只收你要的乐章",
        "icons": ("bilibili",), "chip": "长按封面展开选集",
        "and": ("and_multip_select", 1.20, 6.50),
        "spot_at": 5.40,
        "spots_a": ((0.045, 0.558, 0.145, 0.805, 14), (0.565, 0.904, 0.962, 0.962, 24)),
        "cards": [
            {"title": "勾选你要的乐章", "sub": "不必把整条合集全收进歌单", "icon": "check_box", "pos": (736, 446),
             "align": "left", "targets": (pm(0.145, 0.65),)},
            {"title": "批量加入或下载", "sub": "按原顺序一次加入歌单", "icon": "download", "pos": (736, 684),
             "align": "left", "targets": (pm(0.565, 0.933),)},
        ],
    },
    # 03 · Android Grouped Multi-P Queue (25.40 - 34.70)
    {
        "start": 25.40, "end": 34.70, "kind": "phone", "theme": "charcoal",
        "tag": "分 P 归组", "headline": "分 P 折叠成组，按原序连播",
        "icons": ("bilibili",), "chip": "队列再长也一目了然",
        "and": ("and_queue_grouped", 1.20, 6.00),
        "spot_at": 4.90,
        "spots_a": ((0.025, 0.356, 0.975, 0.672, 14),),
        "cards": [
            {"title": "连续分 P 自动收折", "sub": "同一投稿分 P 归成一组", "icon": "layers", "pos": (736, 446),
             "align": "left", "targets": (pm(0.975, 0.50),)},
            {"title": "按原顺序连播", "sub": "切到任一乐章都能接上后面", "icon": "play", "pos": (736, 668),
             "align": "left", "targets": ()},
        ],
    },
    # 04 · Android Chapters & Timestamp Jump (34.70 - 44.20)
    {
        "start": 34.70, "end": 44.20, "kind": "chapters", "theme": "bronze",
        "tag": "乐章直跳", "headline": "长录音，按乐章与时间戳直跳",
        "icons": ("bilibili",), "chip": "进度条刻度 · 评论直达",
        "and": ("and_chapters_hd", 0.0, 4.50),
        "tick_src": ("and_chapters_hd", 1.80, (0, 1985, 1280, 580)),
        "spot_at": 4.65,
        "spots_a": ((0.025, 0.175, 0.42, 0.476, 14), (0.142, 0.706, 0.43, 0.822, 14)),
        "cards": [
            {"title": "点简介章节直跳", "sub": "", "icon": "list", "pos": (826, 434),
             "targets": (pm(0.42, 0.325),)},
            {"title": "评论时间也能跳", "sub": "", "icon": "comment", "pos": (826, 804),
             "targets": (pm(0.43, 0.764),)},
        ],
    },
    # 05 · Dual Unified Aggregate Search (44.20 - 53.60)
    {
        "start": 44.20, "end": 53.60, "kind": "dual", "theme": "charcoal",
        "tag": "聚合搜索", "headline": "一次搜索，汇总各平台录音",
        "icons": ("bilibili", "netease", "qq", "youtube"), "chip": "",
        "desk": ("desk_unified_search", 5.50, 7.40), "and": ("and_search_agg", 4.70, 5.40),
        "spot_at": 2.25,
        "spots_d": ((0.174, 0.149, 0.916, 0.215, 14), (0.558, 0.214, 0.916, 0.266, 12)),
        "spots_a": ((0.030, 0.104, 0.970, 0.168, 18), (0.030, 0.174, 0.968, 0.242, 18)),
        "cards": [
            {"title": "一次搜索全汇总", "sub": "不用反复切平台", "icon": "search", "pos": (1210, 174),
             "targets": (pd(0.62, 0.149), pa(0.03, 0.136))},
            {"title": "中英文自动关联", "sub": "译名原文同步查", "icon": "layers", "pos": (1210, 424),
             "targets": (pa(0.03, 0.268),)},
            {"title": "自选搜索平台", "sub": "排序或按平台分组", "icon": "filter", "pos": (1210, 646),
             "targets": (pd(0.74, 0.266), pa(0.03, 0.210))},
        ],
    },
    # 06 · Android Feed & Classical Radar (53.60 - 61.00)
    {
        "start": 53.60, "end": 61.00, "kind": "phone", "theme": "charcoal",
        "tag": "关注与推荐", "headline": "关注只留音乐区，推荐只挑古典",
        "icons": ("bilibili",), "chip": "B 站动态与古典发现",
        "and": ("and_feed_radar", 0.50, 6.80),
        "spot_at": 5.00,
        "spots_a": ((0.030, 0.260, 0.970, 0.355, 14), (0.030, 0.365, 0.970, 0.900, 14)),
        "cards": [
            {"title": "多选关注的 UP 主", "sub": "只看音乐区新投稿，不刷杂讯", "icon": "user", "pos": (736, 446),
             "align": "left", "targets": ()},
            {"title": "随时换一批推荐", "sub": "探索页只为你挑古典录音", "icon": "radar", "pos": (736, 668),
             "align": "left", "targets": (pm(0.970, 0.310),)},
        ],
    },
    # 07 · Dual Smart Playlists (61.00 - 70.80)
    {
        "start": 61.00, "end": 70.80, "kind": "dual", "theme": "charcoal",
        "tag": "智能歌单", "headline": "听过的录音，自动整理成歌单",
        "icons": (), "chip": "不用手动建歌单",
        "desk": ("desk_smart", 2.00, 5.80), "and": ("and_smart_overview", 0.40, 2.20),
        "spot_at": 3.90,
        "spots_d": ((0.175, 0.178, 0.428, 0.224, 10), (0.175, 0.242, 0.916, 0.448, 12)),
        "spots_a": ((0.030, 0.240, 0.630, 0.306, 12), (0.025, 0.312, 0.975, 0.490, 14)),
        "cards": [
            {"title": "按维度浏览收藏", "sub": "作曲家·演奏者·作品", "icon": "folder", "pos": (1210, 340),
             "targets": (pd(0.428, 0.201), pa(0.030, 0.273))},
            {"title": "自动整理歌单", "sub": "听过的录音自动归好类", "icon": "sparkles", "pos": (1210, 578),
             "targets": (pd(0.916, 0.360), pa(0.025, 0.400))},
        ],
    },
    # 08 · Android Work Detail (70.80 - 82.40)
    {
        "start": 70.80, "end": 82.40, "kind": "phone", "theme": "charcoal",
        "tag": "按作品找回", "headline": "忘了收藏，按作品也能找回",
        "chip": "多版本汇在一起",
        "and": ("and_work_detail", 0.40, 6.80),
        "spot_at": 6.60,
        "spots_a": ((0.025, 0.105, 0.975, 0.585, 14),),
        "cards": [
            {"title": "中英文版本聚合", "sub": "同一作品的不同演绎集中展示", "icon": "music", "pos": (736, 446),
             "align": "left", "targets": (pm(0.975, 0.34),)},
            {"title": "分乐章按原序保留", "sub": "点开就能完整连播四个乐章", "icon": "list", "pos": (736, 668),
             "align": "left", "targets": ()},
        ],
    },
    # 09 · Dual Real Listening Stats (82.40 - 92.40) — fresh parity recordings!
    {
        "start": 82.40, "end": 92.40, "kind": "dual", "theme": "charcoal",
        "tag": "实听统计", "headline": "按实听时长，回顾听过的一切",
        "icons": (), "chip": "双端同一套统计口径",
        "desk": ("desk_stats", 11.20, 14.60), "and": ("and_stats_hd", 5.20, 8.60),
        "spot_at": 3.65,
        "spots_d": (
            (0.180, 0.224, 0.968, 0.354, 14),
            (0.180, 0.556, 0.376, 0.602, 10),
        ),
        "spots_a": (
            (0.025, 0.168, 0.975, 0.312, 16),
            (0.025, 0.562, 0.785, 0.626, 12),
        ),
        "cards": [
            {"title": "只算实听时长", "sub": "按实际听过的时长累计", "icon": "clock", "pos": (1210, 384),
             "targets": (pd(0.968, 0.289), pa(0.025, 0.240))},
            {"title": "四维统计排行", "sub": "录音·作曲家·演奏者·作品", "icon": "layers", "pos": (1210, 636),
             "targets": (pd(0.376, 0.579), pa(0.025, 0.594))},
        ],
    },
    # 10 · Android Sleep Timer (92.40 - 100.88) — crystal-clear UI, no spotlight needed!
    {
        "start": 92.40, "end": 100.88, "kind": "phone", "theme": "bronze",
        "tag": "睡前定时", "headline": "定时到了，等这首放完再停",
        "chip": "不再卡在乐章中途",
        "and": ("and_timer_hd", 0.20, 3.80),
        "spot_at": 999.0,
        "spots_a": (),
        "cards": [
            {"title": "播完当前曲目再停", "sub": "也可以选播完当前队列后停止", "icon": "moon", "pos": (736, 446),
             "align": "left", "targets": ()},
            {"title": "完整听完这一乐章", "sub": "睡前不用担心被硬生生掐断", "icon": "clock", "pos": (736, 668),
             "align": "left", "targets": ()},
        ],
    },
    # 11 · Dual Cross-Device Handoff (100.88 - 111.20) — live action is crystal clear, no weird cut box!
    {
        "start": 100.88, "end": 111.20, "kind": "dual", "theme": "charcoal",
        "tag": "跨设备续听", "headline": "手机听到一半，电脑点一下接着听",
        "icons": (), "chip": "进度自动同步 · 回退 3 秒",
        "desk": ("desk_handoff_click", 1.80, 10.00), "and": ("and_hero.png", 0.0, None),
        "spot_at": 999.0,
        "spots_d": (),
        "spots_a": (),
        "cards": [
            {"title": "一键接着播放", "sub": "从手机当前曲目继续", "icon": "devices", "pos": (1210, 412),
             "targets": ()},
            {"title": "自动回退 3 秒", "sub": "刚切设备也不漏掉乐句", "icon": "sync", "pos": (1210, 680),
             "targets": ()},
        ],
    },
    # 12 · Dual E2EE Account & Multi-Platform Sync (111.20 - 120.80)
    {
        "start": 111.20, "end": 120.80, "kind": "dual", "theme": "charcoal",
        "tag": "加密同步", "headline": "哪些账号跟着走，自己选",
        "icons": ("bilibili", "netease", "qq", "youtube"), "chip": "",
        "desk": ("desk_binding", 1.80, 6.20), "and": ("and_binding_hd", 0.20, 2.50),
        "spot_at": 4.60,
        "spots_d": ((0.392, 0.742, 0.955, 0.908, 14),),
        "spots_a": ((0.035, 0.088, 0.965, 0.418, 14),),
        "cards": [
            {"title": "登录信息本机加密", "sub": "服务端只存密文", "icon": "shield", "pos": (1210, 392),
             "targets": ()},
            {"title": "按平台开关同步", "sub": "各平台登录独立开关", "icon": "key", "pos": (1210, 646),
             "targets": (pd(0.955, 0.825), pa(0.035, 0.355))},
        ],
    },
    # 13 · Performance Benchmark (120.80 - 131.60)
    {
        "start": 120.80, "end": 131.60, "kind": "perf", "theme": "charcoal",
        "tag": "性能实测", "headline": "熄屏连播，每小时省电约 37%",
        "sub": "同台 Android 真机实测对比",
    },
    # 14 · Community & Roadmap (131.60 - 140.20)
    {
        "start": 131.60, "end": 140.20, "kind": "roadmap", "theme": "bronze",
        "tag": "未来方向", "headline": "感谢大家的下载与支持",
        "sub": "接下来，我们会继续打磨这些方向",
    },
    # 15 · Closing Brand Card (140.20 - 147.60)
    {
        "start": 140.20, "end": 147.60, "kind": "outro", "theme": "charcoal",
    },
]


def grab_frame(spec, t: float, crop=None) -> np.ndarray:
    name, *_ = spec
    p = MEDIA[name]
    if p.suffix.lower() in (".png", ".webp", ".jpg"):
        im = cv2.cvtColor(np.asarray(Image.open(p).convert("RGB")), cv2.COLOR_RGB2BGR)
        if crop:
            x, y, w, h = crop
            im = im[y : y + h, x : x + w]
        return im
    with av.open(str(p)) as c:
        s = c.streams.video[0]
        c.seek(int(max(0.0, t - 0.3) / float(s.time_base)), stream=s)
        got = None
        for f in c.decode(s):
            got = f
            if f.time is not None and f.time >= t:
                break
        arr = got.to_ndarray(format="bgr24")
        if crop:
            x, y, w, h = crop
            arr = arr[y : y + h, x : x + w]
        return arr


def stream_spec(spec, n: int, crop=None):
    name, t0, hold_t = spec
    p = MEDIA[name]
    if p.suffix.lower() in (".png", ".webp", ".jpg"):
        im = grab_frame(spec, 0.0, crop)
        yield from [im] * n
        return
    with av.open(str(p)) as c:
        s = c.streams.video[0]
        s.thread_count = 4
        s.thread_type = "AUTO"
        dur = float(s.duration * s.time_base) if s.duration else float(c.duration) / 1e6
        sa = max(0.0, min(float(t0), max(0.0, dur - 0.1)))
        sb = (dur - 0.05) if hold_t is None else min(float(hold_t), dur - 0.05)
        sb = max(sa + 0.05, sb)
        if sa > 0.4:
            c.seek(int(max(0.0, sa - 0.35) / float(s.time_base)), stream=s)
        gen = c.decode(s)
        f = next(gen)
        while f.time is not None and f.time < sa - 0.02:
            nxt_try = next(gen, None)
            if nxt_try is None:
                break
            f = nxt_try
        nxt = next(gen, None)
        cached = None
        for i in range(n):
            t = min(sb, sa + i / FPS)
            while nxt is not None and nxt.time is not None and nxt.time <= t:
                f = nxt
                nxt = next(gen, None)
                cached = None
            if cached is None:
                arr = f.to_ndarray(format="bgr24")
                if crop:
                    x, y, w, h = crop
                    arr = arr[y : y + h, x : x + w]
                cached = arr
            yield cached


@lru_cache(4)
def hero_static_sprite() -> np.ndarray:
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    lg = mov_logo(132)
    im.paste(lg, (80, 40), lg)
    d.text((238, 106), "Mov.", font=font(GB, 90), fill=INK, anchor="lm")
    d.line((510, 62, 510, 152), fill=GOLD, width=2)
    d.text((548, 78), "古典乐迷的音乐播放器", font=font(SERIF_CN, 54), fill=INK, anchor="lm")
    d.text((550, 140), "跨平台歌单 · 双端同步", font=font(CN, 30), fill=GOLD, anchor="lm")
    ps, gap, rx1, cy = 54, 12, W - 70, 106
    for idx, k in enumerate(reversed(("local", "bilibili", "netease", "qq", "youtube", "more"))):
        bx1 = rx1 - idx * (ps + gap)
        bx0 = bx1 - ps
        d.rounded_rectangle((bx0, cy - ps // 2, bx1, cy + ps // 2), radius=14, fill=(38, 31, 25, 240), outline=(104, 86, 66, 220), width=2)
        ic_name = f"{k}_dark" if k == "local" else ("more_gold" if k == "more" else k)
        ic = load_icon(ic_name, 34)
        im.paste(ic, (bx0 + (ps - 34) // 2, cy - 17), ic)
    return pil_to_bgra(im)


@lru_cache(2)
def perf_plate() -> np.ndarray:
    c = make_bg("charcoal").copy()
    blit_bgra(c, header_sprite("性能实测", "熄屏连播，每小时省电约 37%", right_chip="同台 Android 真机实测对比"), 0, 0)
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    for x, t, col, fn in [(140, "测试项目", INK, BOLD), (760, "Mov.", GOLD, GB), (1300, "哔哩哔哩", INK, BOLD)]:
        d.text((x, 228), t, font=font(fn, 38), fill=col, anchor="lm")
    rows = [
        ("battery", "熄屏连播耗电", "78.9 mAh/h", "124.5 mAh/h"),
        ("bolt", "冷启动耗时", "315 ms", "856 ms"),
        ("memory", "后台播放内存", "205 MB", "1,130 MB"),
        ("shield", "后台常驻内存", "97.5 MB", "744.2 MB"),
    ]
    for j, (ic_k, lbl, m_val, b_val) in enumerate(rows):
        yy = 340 + j * 144
        d.rounded_rectangle((100, yy - 54, 1820, yy + 68), radius=22, fill=(36, 29, 23, 215), outline=(232, 184, 108, 65), width=2)
        d.ellipse((136, yy - 24, 192, yy + 32), fill=BADGE_BG)
        ic = load_icon(ic_k, 30)
        ov.paste(ic, (149, yy - 11), ic)
        d.text((220, yy + 4), lbl, font=font(CN, 34), fill=INK, anchor="lm")
        d.text((760, yy - 12), m_val, font=font(ROMAN, 38), fill=GOLD, anchor="lm")
        d.text((1300, yy - 12), b_val, font=font(ROMAN, 38), fill=SOFT, anchor="lm")
    d.text((104, 988), "冷启动与常驻内存为最新真机复测；耗电与播放内存沿用前次 A/B 实测。", font=font(CN, 26), fill=DIM_INK, anchor="lm")
    blit_bgra(c, pil_to_bgra(ov), 0, 0)
    return c


@lru_cache(2)
def roadmap_cards_bgra() -> list[tuple[np.ndarray, int, int]]:
    items = [
        ("macos_gold", "macOS 客户端", "Mac 端原生适配", "已在规划与开发路线中"),
        ("community_gold", "社区统计与推荐", "看看大家都在听什么", "基于匿名统计发掘好演录"),
        ("more_gold", "更多音乐来源", "持续拓展平台", "不止现有音源，逐步接入"),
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
        d.text((56, 214), title, font=font(BOLD, 42), fill=INK, anchor="lm")
        d.line((56, 266, 126, 266), fill=GOLD, width=3)
        d.text((56, 332), l1, font=font(CN, 32), fill=GOLD, anchor="lm")
        d.text((56, 396), l2, font=font(CN, 28), fill=SOFT, anchor="lm")
        out.append((pil_to_bgra(ov), x0 + idx * (cw + gap) - 12, y0 - 12))
    return out


@lru_cache(2)
def outro_plate() -> np.ndarray:
    c = make_bg("charcoal").copy()
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    lg = mov_logo(232)
    ov.paste(lg, (616, 178), lg)
    d.text((898, 286), "Mov.", font=font(GB, 152), fill=INK, anchor="lm")
    d.text((W // 2, 504), "免费  ·  无广告  ·  开源", font=font(CN, 38), fill=GOLD, anchor="mm")
    d.text((W // 2, 578), "Android      /      Windows", font=font(ROMAN, 38), fill=SOFT, anchor="mm")
    pill_y = 702
    d.rounded_rectangle((310, pill_y - 46, 872, pill_y + 46), radius=24, fill=CARD_BG, outline=CARD_BORDER, width=2)
    ic_w = load_icon("globe_gold", 36)
    ov.paste(ic_w, (356, pill_y - 18), ic_w)
    d.text((410, pill_y), "mov-download.pages.dev", font=font(ROMAN, 36), fill=GOLD, anchor="lm")
    d.rounded_rectangle((908, pill_y - 46, 1610, pill_y + 46), radius=24, fill=CARD_BG, outline=CARD_BORDER, width=2)
    ic_g = load_icon("github_dark", 42)
    ov.paste(ic_g, (950, pill_y - 21), ic_g)
    d.text((1008, pill_y), "github.com/restinnotes/Mov", font=font(ROMAN, 34), fill=INK, anchor="lm")
    d.text((W // 2, 956), "J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II — Dinu Lipatti (1950)", font=font(CN, 25), fill=DIM_INK, anchor="mm")
    blit_bgra(c, pil_to_bgra(ov), 0, 0)
    return c


def compose_scene(sc: dict, fd, fa, ftick, a_spot: float, frame_i: int) -> np.ndarray:
    kind = sc["kind"]
    if kind == "hero_dual":
        c = make_bg("charcoal").copy()
        place_frame(c, fd, (72, 240, 1072, 670), 18)
        place_frame(c, fa, (1330, 198, 434, 822), 30)
        blit_bgra(c, hero_static_sprite(), 0, 0)
        blit_bgra(c, *label_sprite("Windows", 72 + 536, 944))
        blit_bgra(c, *label_sprite("Android", 1330 + 217, 1046))
        return c

    if kind == "dual":
        c = make_bg(sc["theme"]).copy()
        place_frame(c, fd, DESK_RECT, 16, sc["spots_d"], 76 * a_spot)
        place_frame(c, fa, AND_RECT, 32, sc["spots_a"], 70 * a_spot)
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], sc["icons"], sc["chip"]), 0, 0)
        blit_bgra(c, *label_sprite("Windows", DESK_RECT[0] + DESK_RECT[2] // 2, DESK_RECT[1] + DESK_RECT[3] + 34))
        blit_bgra(c, *label_sprite("Android", AND_RECT[0] + AND_RECT[2] // 2, AND_RECT[1] + AND_RECT[3] + 34))
        for card in sc["cards"]:
            if a_spot > 0.01 and card["targets"]:
                blit_bgra(c, *connector_sprite(card["title"], card["sub"], card["icon"], card["pos"], card["targets"], card.get("align", "center")), alpha=a_spot)
        for card in sc["cards"]:
            # ALWAYS warm-dark card — zero color flashing!
            blit_bgra(c, *dark_card_sprite(card["title"], card["sub"], card["icon"], card["pos"], card.get("align", "center")))
        return c

    if kind == "phone":
        c = make_bg(sc["theme"]).copy()
        place_frame(c, fa, PHONE_MAIN, 34, sc["spots_a"], 76 * a_spot)
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], sc.get("icons", ()), sc["chip"]), 0, 0)
        blit_bgra(c, *label_sprite("Android", PHONE_MAIN[0] + PHONE_MAIN[2] // 2, PHONE_MAIN[1] + PHONE_MAIN[3] + 34))
        for card in sc["cards"]:
            if a_spot > 0.01 and card["targets"]:
                blit_bgra(c, *connector_sprite(card["title"], card["sub"], card["icon"], card["pos"], card["targets"], card.get("align", "center")), alpha=a_spot)
        for card in sc["cards"]:
            blit_bgra(c, *dark_card_sprite(card["title"], card["sub"], card["icon"], card["pos"], card.get("align", "center")))
        return c

    if kind == "chapters":
        c = make_bg(sc["theme"]).copy()
        place_frame(c, fa, PHONE_MAIN, 34, sc["spots_a"], 82 * a_spot)
        place_frame(c, ftick, (1130, 560, 690, 312), 24, ((0.04, 0.10, 0.96, 0.46, 14),), 72 * a_spot)
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], sc.get("icons", ()), sc["chip"]), 0, 0)
        blit_bgra(c, *chapters_diagram_sprite(1130, 178, 1820, 448))
        for card in sc["cards"]:
            if a_spot > 0.01 and card["targets"]:
                blit_bgra(c, *connector_sprite(card["title"], card["sub"], card["icon"], card["pos"], card["targets"], "center"), alpha=a_spot)
        for card in sc["cards"]:
            blit_bgra(c, *dark_card_sprite(card["title"], card["sub"], card["icon"], card["pos"], "center"))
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
        blit_bgra(c, header_sprite(sc["tag"], sc["headline"], right_chip=sc["sub"]), 0, 0)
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
        ft = grab_frame((sc["tick_src"][0], sc["tick_src"][1], None), sc["tick_src"][1], sc["tick_src"][2]) if "tick_src" in sc else None
        fr = compose_scene(sc, fd, fa, ft, 1.0, 320)
        if i == 0:
            cv2.imwrite(str(WORK / "cover_b.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 94])
        thumbs.append(cv2.resize(fr, (480, 270), interpolation=cv2.INTER_AREA))
        print(f"{i:02d} {sc['start']:6.2f}-{sc['end']:6.2f}s  {kind:9s}  {sc.get('headline') or sc.get('title') or 'Outro'}", flush=True)
    grid = np.vstack([np.hstack(thumbs[j : j + 4]) for j in range(0, len(thumbs), 4)])
    out_img = WORK / "gallery_b.jpg"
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
    raw_mp4 = WORK / "lipatti_b_picture.mp4"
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
        n = round(sc["end"] * FPS) - round(sc["start"] * FPS)
        fade = 22 if sc["kind"] != "outro" else 42
        gd = stream_spec(sc["desk"], n) if "desk" in sc else None
        ga = stream_spec(sc["and"], n, AND_CROP) if "and" in sc else None
        ft = grab_frame((sc["tick_src"][0], sc["tick_src"][1], None), sc["tick_src"][1], sc["tick_src"][2]) if "tick_src" in sc else None
        prev_src = (None, None)
        cached_spot = None
        spot_at = sc.get("spot_at", 999.0)

        for j in range(n):
            fd = next(gd) if gd else None
            fa = next(ga) if ga else None
            t = j / FPS
            a_spot = ease((t - spot_at) / 0.35) if spot_at < 90 else 0.0
            same_src = (fd is prev_src[0] and fa is prev_src[1])
            if same_src and abs(a_spot - 1.0) < 0.002 and cached_spot is not None and j >= fade:
                fr = cached_spot
            elif same_src and sc["kind"] in ("dual", "phone", "chapters", "hero_dual", "outro") and a_spot <= 0.001 and last_fr is not None and j > fade and sc["kind"] != "perf":
                fr = last_fr
            else:
                fr = compose_scene(sc, fd, fa, ft, a_spot, j)
                if abs(a_spot - 1.0) < 0.002 and t >= spot_at + 0.40:
                    cached_spot = fr
            prev_src = (fd, fa)
            if i == 0 and j == 30:
                cv2.imwrite(str(OUT / "Mov-Overview-Lipatti-Cover.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 95])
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
        assert total == round(sc["end"] * FPS), f"scene {i}: {total} != {round(sc['end'] * FPS)}"
        print(f"scene {i:02d}/{len(SCENES)-1}: {total} frames ({total/FPS:.2f}s)", flush=True)
    enc.stdin.close()
    assert enc.wait() == 0, "ffmpeg encode failed"

    chapters = [
        (0.0, "Mov. 跨平台古典音乐播放器"),
        (7.20, "多平台统一队列与分 P 选集"),
        (34.70, "长录音乐章与时间戳直跳"),
        (44.20, "多平台聚合搜索与古典推荐"),
        (61.00, "智能歌单：自动整理与按作品找回"),
        (82.40, "双端实听时长统计与睡眠定时"),
        (100.88, "跨设备「在此继续」与加密同步"),
        (120.80, "Android 性能实测"),
        (131.60, "社区支持与未来方向"),
        (140.20, "Mov. & GitHub"),
    ]
    meta = ";FFMETADATA1\n"
    for i, (t, s) in enumerate(chapters):
        end = chapters[i + 1][0] if i + 1 < len(chapters) else SCENES[-1]["end"]
        meta += f"[CHAPTER]\nTIMEBASE=1/1000\nSTART={round(t * 1000)}\nEND={round(end * 1000)}\ntitle={s}\n"
    chap_file = WORK / "chapters_b.txt"
    chap_file.write_text(meta, encoding="utf-8")

    final_mp4 = OUT / "Mov-Overview-Lipatti.mp4"
    sp.run([
        "ffmpeg", "-v", "error", "-y", "-i", str(raw_mp4), "-i", str(chap_file),
        "-map", "0:v:0", "-map", "0:a:0", "-map_metadata:g", "1:g", "-map_chapters", "1",
        "-c", "copy", "-movflags", "+faststart",
        "-metadata", "title=Mov. 古典乐迷的音乐播放器",
        "-metadata", "comment=J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II | Piano: Dinu Lipatti (1950 Geneva)",
        str(final_mp4),
    ], check=True)

    # Transcode web MP4 strictly under Cloudflare Pages 25 MiB limit (30fps, 960k video / 192k audio ≈ 20 MB)
    web_mp4 = WEB_OUT / "mov-overview.mp4"
    sp.run([
        "ffmpeg", "-v", "error", "-y", "-i", str(final_mp4),
        "-vf", "fps=30", "-c:v", "libx264", "-preset", "medium",
        "-b:v", "960k", "-maxrate", "1400k", "-bufsize", "2800k",
        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "192k",
        "-movflags", "+faststart", str(web_mp4),
    ], check=True)

    # Update website cover.webp
    cover_jpg = OUT / "Mov-Overview-Lipatti-Cover.jpg"
    Image.open(cover_jpg).convert("RGB").save(WEB_OUT / "cover.webp", "WEBP", quality=88, method=6)

    # Full verification tile sheet
    sp.run([
        "ffmpeg", "-v", "error", "-xerror", "-i", str(final_mp4),
        "-map", "0:v:0", "-vf", "fps=1/3,scale=320:180,tile=5x10",
        "-frames:v", "1", "-q:v", "2", "-y", str(WORK / "check_b.jpg"),
        "-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-",
    ], check=True)
    print(f"MASTER: {final_mp4} ({final_mp4.stat().st_size / 1048576:.2f} MiB)", flush=True)
    print(f"WEB:    {web_mp4} ({web_mp4.stat().st_size / 1048576:.2f} MiB)", flush=True)


if __name__ == "__main__":
    if "preview" in sys.argv:
        build_gallery()
    else:
        render_full()
