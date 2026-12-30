"""Build the Mov. cross-platform real-device demo film (228.6s, 16:9, 30 fps).

Musical canvas:
- Artur Schnabel — Beethoven Piano Sonata No. 30 in E major, Op. 109, I (Vivace, ma non troppo)
  Full film duration (228.6s) aligns naturally to the movement's phrasing and final decay.

Design principles:
- Truly unhurried, breathable pacing: generous reading holds, calm 0.75-0.95x real-device playback.
- Minimal copy & zero tech jargon: concise headlines and short human subtitles only.
- Pure vector icons for multi-platform & multi-source indicators (Bilibili, NetEase, YouTube, Local,
  Android, Windows, macOS, Linux) rendered natively via Skia SVGDOM.
- Full Desktop tour: walks through every major Desktop page (Home, Explore bilingual expansion,
  Library, Smart Lists, Recent Plays, Playback Stats, Fullscreen Split Player with chapters & queue).
- Real-device efficiency showcase (commit a26637b): visual comparison of startup speed, screen-off
  battery drain, and background memory vs Bilibili official app.
"""

import argparse
import math
import shutil
import subprocess
from concurrent.futures import ProcessPoolExecutor
from functools import lru_cache
from pathlib import Path

import numpy as np
import skia as sk
from PIL import Image

ROOT = Path(__file__).resolve().parent
REPO = ROOT.parents[1]
CLIPS_DIR = REPO / ".tmp" / "demo_clips"
SCOUT_DESK = REPO / ".tmp" / "scout_desk"
ICON_DARK = REPO / "icon" / "mov-dark.png"
OUT = REPO / "dist" / "mov-film"
OUT.mkdir(exist_ok=True, parents=True)

W, H, FPS = 1600, 900, 30
TOTAL_DUR = 228.6

# Hero centered Android phone (exact 1280:2772 aspect ratio)
SCR_W, SCR_H = 364, 788
SCR_X = (W - SCR_W) // 2  # 618
SCR_Y = 76                # bottom = 864
SCR_R = 32
BEZEL = 10

# Hero Desktop window for Act 06 (exact 1346:842 aspect ratio -> 1008x630)
DESK_W, DESK_H = 1008, 630
DESK_X, DESK_Y = 54, 150
DESK_R = 14

# Dual-device side-by-side geometry for Act 07 (Phone + Sync Bridge + Desktop)
SYNC_PH_W, SYNC_PH_H = 274, 594
SYNC_PH_X, SYNC_PH_Y = 76, 134
SYNC_PH_R, SYNC_PH_BEZEL = 25, 8

SYNC_DK_W, SYNC_DK_H = 896, 560
SYNC_DK_X, SYNC_DK_Y = 628, 150
SYNC_DK_R = 12

R = sk.Rect.MakeXYWH
SAMPLING = sk.SamplingOptions(sk.FilterMode.kLinear, sk.MipmapMode.kLinear)

# Editorial warm-dark palette
IVORY = 0xFFF7F0E4
SOFT = 0xFFCFC6B8
MUTED = 0xFF9C9386
GOLD = 0xFFF5C67E
AMBER = 0xFFE59D4A
BLUE = 0xFF8BC4FF
GREEN = 0xFF8CD9A3
CORAL = 0xFFEC7B76
INK = 0xFF171410
CARD_BG = 0xFF1F1A15
CARD_BG_DARK = 0xFF171310
PHONE_BODY = 0xFF0E0D0C
BEZEL_RIM = 0xFF564B3F

FACES = {
    "cn": ("Microsoft YaHei", 400),
    "heavy": ("Microsoft YaHei", 700),
    "title": ("Noto Serif SC", 700),
    "serif": ("Georgia", 400),
    "cap": ("Segoe UI", 600),
    "num": ("Segoe UI", 300),
}

# 7-Act Musical Timeline (total = 228.6s, matching Schnabel Beethoven Op. 109 Mvt 1)
# Seg 0:   0.0 ->   6.6  Opening (6.6s)
# Seg 1:   6.6 ->  34.6  01 · 首页追更 (28.0s)
# Seg 2:  34.6 ->  64.6  02 · 分 P 与探索 (30.0s)
# Seg 3:  64.6 ->  89.6  03 · 三页播放页 (25.0s)
# Seg 4:  89.6 -> 114.6  04 · 媒体库与统计 (25.0s)
# Seg 5: 114.6 -> 130.6  05 · 轻快 · 省电 (16.0s)
# Seg 6: 130.6 -> 198.6  06 · 桌面端全页面 (68.0s)
# Seg 7: 198.6 -> 220.6  07 · 跨端云同步 (22.0s)
# Seg 8: 220.6 -> 228.6  Closing (8.0s)
ACT_RANGES = [
    (6.6, 34.6, "01", "首页追更"),
    (34.6, 64.6, "02", "分 P 与探索"),
    (64.6, 89.6, "03", "三页播放页"),
    (89.6, 114.6, "04", "媒体库与统计"),
    (114.6, 130.6, "05", "轻快 · 省电"),
    (130.6, 198.6, "06", "桌面端全页面"),
    (198.6, 220.6, "07", "跨端云同步"),
]

SEGMENTS = [
    (0, 0.0, 6.6),
    (1, 6.6, 34.6),
    (2, 34.6, 64.6),
    (3, 64.6, 89.6),
    (4, 89.6, 114.6),
    (5, 114.6, 130.6),
    (6, 130.6, 198.6),
    (7, 198.6, 220.6),
    (8, 220.6, 228.6),
]

# Whisper-subtle tactile cues synced to real clicks/taps/swipes
TAP_EVENTS = [
    (14.70, 0.0),   # Act 01: tap UP filter
    (18.90, 0.0),   # Act 01: tap 八桥检校
    (24.80, 0.0),   # Act 01: tap 图文与转发
    (40.70, 0.0),   # Act 02: tap 48h Tchaikovsky
    (49.10, 0.0),   # Act 02: tap 探索
    (54.80, 0.0),   # Act 02: tap search chip
    (93.70, 0.0),   # Act 04: tap Bili icon
    (97.40, 0.0),   # Act 04: tap All icon
    (98.80, 0.0),   # Act 04: tap Bach playlist
    (102.50, 0.0),  # Act 04: tap Stats icon
    (108.40, 0.0),  # Act 04: tap 作曲家
    (201.90, -0.55),# Act 07: tap 同步 on Android
]

CLICK_EVENTS = [
    (139.60, -0.25), # Act 06: Desktop 探索
    (141.70, 0.05),  # Act 06: Desktop busch quartet chip
    (150.60, -0.25), # Act 06: Desktop 媒体库
    (158.60, -0.25), # Act 06: Desktop 智能歌单
    (166.60, -0.25), # Act 06: Desktop 最近播放
    (174.60, -0.25), # Act 06: Desktop 播放统计
    (184.60, 0.10),  # Act 06: Desktop 展开全屏双栏播放页
]

SWIPE_EVENTS = [
    (73.50, "left"),   # Act 03: swipe left -> Queue
    (83.10, "right"),  # Act 03: swipe back -> Center
    (85.10, "right"),  # Act 03: swipe right -> Comments
]

SYNC_EVENTS = [
    202.20,  # Act 07: Phone -> Cloud -> Desktop shimmer
]

# --- Official & Clean Vector SVG Icons (zero text clutter for multi-platform) ---

SVG_ICONS = {
    # Music sources (exact paths from MovSourceMark.vue)
    "bilibili": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">'
        '<path fill="#29B6F6" d="M278.9,148.2c14.3,-8.2 32.6,-9.4 47.8,-2.7 11.4,4.7 20,13.8 29.2,21.6 '
        '38.1,32.9 76,66.3 114.3,99h80.4c38.3,-32.8 76.1,-66 114.2,-99 9.3,-7.8 17.9,-16.9 29.3,-21.7 '
        '14.7,-6.5 32.5,-5.6 46.6,2 16.6,8.6 28.1,26.3 28.8,45 1,13.6 -3.8,27.3 -12.3,37.8 -7.5,8.3 '
        '-16.5,15.2 -24.9,22.7 -5.3,4.4 -10.1,9.5 -16,13.2 23.7,0 47.3,-0.3 70.9,0.2 31.1,0.8 61.4,14.6 '
        '82.9,37.2 22.6,22.2 35.5,53.6 35.5,85.2 0.1,108.4 0,216.9 0.1,325.4 -0.1,16.4 0.8,33 -2.8,49.2 '
        '-6.7,33 -28.8,61.6 -57,79.4a121.3,121.3 0,0 1,-64.7 17.8H263.3c-17,-0.1 -34.3,0.9 -51,-2.9 '
        '-32.1,-6.5 -60,-27.6 -77.8,-54.6a121.1,121.1 0,0 1,-19.3 -67v-321.5c0.1,-16.5 -0.9,-33.2 '
        '2.5,-49.4 10.2,-52.9 58.9,-96.1 113,-98.5 24.6,-0.8 49.3,-0.2 73.9,-0.3 -11.6,-8.4 -21.8,-18.5 '
        '-32.8,-27.8a55,55 0,0 1,-20.5 -45.9c0.7,-18.2 11.7,-35.6 27.6,-44.3m-13.1,221.8c-21,3.7 -38.9,20.3 '
        '-44.7,40.8a76.5,76.5 0,0 0,-2.4 21.7c0.1,89 -0.1,178.1 0.1,267.2 -0.4,24.2 16.3,47.2 39.1,54.9 '
        '8.1,3 16.9,3 25.4,3.1 153.2,-0.1 306.4,0.1 459.6,-0.1 22.5,0.9 44.1,-13.1 53.6,-33.3 5.8,-11.6 '
        '5.7,-24.7 5.5,-37.4v-248.8c0,-9.1 0.3,-18.5 -2.3,-27.3a58.8,58.8 0,0 0,-36.9 -38.7c-9.8,-3.6 '
        '-20.4,-3 -30.7,-3.1H292.5c-8.9,0 -17.8,-0.3 -26.6,1z"/>'
        '<path fill="#29B6F6" d="M358.7,455.5c14.6,-1.5 29.8,3.3 41,12.8 12.4,10.2 19.6,26.1 19.8,42.1 '
        '0.4,19.4 0.1,38.9 0.1,58.3 0,12.8 -3.4,25.8 -11.3,35.9a55,55 0,0 1,-48.5 21.8,54.9,54.9,0,0,1 '
        '-44,-28.3c-6.8,-11.7 -7.4,-25.5 -7.2,-38.6 0.4,-18.8 -1,-37.8 0.9,-56.6a55.3,55.3 0,0 1,49.3 '
        '-47.5zM651.2,455.5a55.2,55.2 0,0 1,60.7 53c0.8,18.2 0.1,36.5 0.4,54.7 0.1,12.8 -1.4,26.1 -8.5,37.1 '
        '-10.2,17 -30.3,27.5 -50.2,26.1a55,55 0,0 1,-43.4 -25c-7.9,-11.8 -9.5,-26.3 -9.1,-40.1 0.4,-18.7 '
        '-0.7,-37.5 0.6,-56.2 1.8,-25.6 23.9,-47.5 49.4,-49.7z"/></svg>'
    ),
    "netease": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">'
        '<path fill="#F04E5E" d="M521.6,53.5c-260.5,0 -471.7,211.1 -471.7,471.7s211.1,471.7 471.7,471.7 '
        '471.7,-211.1 471.7,-471.7S782.1,53.5 521.6,53.5zM741.9,670.9c-19.3,55 -72.6,107.2 -135.9,131.5 '
        '-33.5,13.2 -101.2,17.6 -138,8.8C302.4,772.6 217.8,563.1 306.3,411.8c29.1,-50 108.3,-117.7 '
        '137.5,-117.7 6.6,0 16.5,5 21.4,10.4 17.6,19.3 8.8,33.6 -38.5,67.1 -67.1,47.9 -96.3,101.8 '
        '-96.3,177.7 0,61.6 23.1,114.4 69.3,156.7 38,34.7 68.2,46.8 121,47.3 73.7,0 126.5,-31.3 '
        '157.3,-93.5 16.5,-33.5 17.1,-38 14.9,-84.7 -2.2,-42.3 -4.4,-52.8 -18.7,-75.4 -15.4,-24.8 '
        '-62.7,-58.8 -70.9,-51.1 -1.6,2.2 1.6,23.1 8.3,46.8 6.1,23.7 11,47.9 11,53.9 0,44.6 -34.7,90.7 '
        '-76.5,102.3 -70.9,19.3 -128.7,-35.2 -128.7,-121.6 0,-59.9 29.7,-105.1 84.7,-129.8l19.8,-8.8 '
        '-2.2,-47.3c-2.7,-42.9 -1.6,-48.9 9.4,-63.3 27,-33.5 70.9,-45.7 108.3,-29.7 22.5,9.4 45.7,32.4 '
        '45.7,45.1 0,12.6 -14.9,30.8 -25.3,30.8 -3.8,0 -17.1,-4.9 -29.1,-11.5 -27,-13.7 -39,-12.1 '
        '-49.5,6.6 -6.6,12.1 -7.2,18.7 -1.6,36.9 6.1,20.3 8.8,22.5 33,28.6 62.1,14.9 104,52.2 128.7,115'
        'C755.1,543.3 756.8,629.6 741.9,670.9z"/>'
        '<path fill="#F04E5E" d="M503.2,472.1c-16.5,10.3 -33,42.3 -33,65.5 0,19.6 13.4,46.9 25.8,53.6 '
        '22.7,12.4 56.7,-8.8 56.7,-35.1 0,-7.7 -4.1,-32 -8.8,-54.1C533.6,458.2 530,455.6 503.2,472.1z"/></svg>'
    ),
    "youtube": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">'
        '<path fill="#FF443A" d="M426.7,682.7L426.7,384l256,149.8L426.7,682.7zM1013.8,327.1s-10,-71 '
        '-40.7,-102.4c-39,-41.1 -82.6,-41.3 -102.6,-43.6C727.2,170.7 512.2,170.7 512.2,170.7h-0.4s-215,0 '
        '-358.2,10.5c-20.1,2.4 -63.7,2.6 -102.7,43.6 -30.7,31.3 -40.7,102.4 -40.7,102.4S0,410.5 0,494'
        'v78.3c0,83.5 10.2,166.9 10.2,166.9s10,71 40.7,102.4c39,41.1 90.2,39.8 112.9,44.1C245.8,893.6 '
        '512,896 512,896s215.2,-0.3 358.4,-10.8c20.1,-2.4 63.7,-2.6 102.6,-43.7 30.7,-31.3 40.7,-102.4 '
        '40.7,-102.4s10.2,-83.4 10.2,-166.9v-78.3c0,-83.5 -10.2,-166.9 -10.2,-166.9z"/></svg>'
    ),
    "local": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">'
        '<path fill="none" stroke="#F5C67E" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" '
        'd="M3 6.5A1.5 1.5 0 0 1 4.5 5h4.8l2 2h8.2A1.5 1.5 0 0 1 21 8.5v9A1.5 1.5 0 0 1 19.5 19h-15A1.5 1.5 0 0 1 3 17.5Z"/></svg>'
    ),
    # Operating Systems (clean iconic silhouettes)
    "android": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">'
        '<path fill="#8CD9A3" d="M17.523 15.341a1 1 0 1 1 0-2 1 1 0 0 1 0 2m-11.046 0a1 1 0 1 1 0-2 1 1 0 0 1 0 2'
        'm11.405-6.02 1.997-3.46a.416.416 0 0 0-.152-.567.416.416 0 0 0-.568.152L17.136 8.95'
        'C15.61 8.25 13.87 7.86 12 7.86c-1.87 0-3.61.39-5.136 1.09L4.84 5.446a.416.416 0 0 0-.568-.152'
        '.416.416 0 0 0-.152.567l1.997 3.46C2.688 11.186.343 14.658 0 18.761h24c-.344-4.103-2.688-7.575-6.118-9.44"/></svg>'
    ),
    "windows": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">'
        '<path fill="#8BC4FF" d="M2 3.7 10.7 2.5v8.8H2V3.7zm9.7-1.3L22 1v10.3H11.7V2.4z'
        'M2 12.7h8.7v8.8L2 20.3v-7.6zm9.7 0H22V23l-10.3-1.4v-8.9z"/></svg>'
    ),
    "macos": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">'
        '<path fill="#F7F0E4" d="M18.71 19.5c-.83 1.24-1.71 2.45-3.05 2.47-1.34.03-1.77-.79-3.29-.79'
        '-1.53 0-2 .77-3.27.82-1.31.05-2.3-1.32-3.14-2.53C4.25 17 2.94 12.45 4.7 9.39c.87-1.52 2.43-2.48'
        ' 4.12-2.51 1.28-.02 2.5.87 3.29.87.78 0 2.26-1.07 3.81-.91.65.03 2.47.26 3.64 1.98-.09.06-2.17'
        ' 1.28-2.15 3.81.03 3.02 2.65 4.03 2.68 4.04-.03.07-.42 1.44-1.38 2.83M15.96 6.33c.64-.78 1.08'
        '-1.86.96-2.94-.93.04-2.06.62-2.72 1.4-.58.68-1.1 1.78-.96 2.84 1.04.08 2.09-.52 2.72-1.3"/></svg>'
    ),
    "linux": (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">'
        '<path fill="#F5C67E" d="M12 2.2c-2.5 0-4.2 1.9-4.2 4.9 0 1.4.2 2.5-.6 3.9-1.1 1.9-2.7 4-2.7 6.3'
        ' 0 2.2 1.6 3.9 4.2 4.3.7.1 1.4.2 2.1.2h2.4c.7 0 1.4-.1 2.1-.2 2.6-.4 4.2-2.1 4.2-4.3 0-2.3-1.6'
        '-4.4-2.7-6.3-.8-1.4-.6-2.5-.6-3.9 0-3-1.7-4.9-4.2-4.9zm-1.4 3.6a.9.9 0 1 1 0 1.8.9.9 0 0 1 0-1.8z'
        'm2.8 0a.9.9 0 1 1 0 1.8.9.9 0 0 1 0-1.8zm-1.4 2.5c1 0 1.9.5 1.9 1.1s-.9 1.2-1.9 1.2-1.9-.6-1.9'
        '-1.2.9-1.1 1.9-1.1zm0 3.7c2 0 3.4 2 3.4 4.5 0 2.1-1.3 3.3-3.4 3.3s-3.4-1.2-3.4-3.3c0-2.5 1.4-4.5 3.4-4.5z"/></svg>'
    ),
}


def clamp(u):
    return 0.0 if u <= 0.0 else (1.0 if u >= 1.0 else u)


def smooth(t, start, length):
    u = clamp((t - start) / length)
    return u * u * (3.0 - 2.0 * u)


def out4(t, start, length):
    return 1.0 - (1.0 - clamp((t - start) / length)) ** 4


def in_out(t, t0, t1, fade_in=0.55, fade_out=0.48):
    if t < t0 or t > t1:
        return 0.0
    a_in = out4(t, t0, fade_in)
    a_out = 1.0 - smooth(t, t1 - fade_out, fade_out)
    return clamp(min(a_in, a_out))


def paint(col, a=1.0, stroke=0.0):
    p = sk.Paint(AntiAlias=True, Color=col, Alphaf=clamp(a))
    if stroke > 0:
        p.setStyle(sk.Paint.kStroke_Style)
        p.setStrokeWidth(stroke)
        p.setStrokeCap(sk.Paint.kRound_Cap)
        p.setStrokeJoin(sk.Paint.kRound_Join)
    return p


def box(c, x, y, w, h, r, col, a=1.0, stroke=0.0):
    if a <= 0.001 or w <= 0 or h <= 0:
        return
    c.drawRoundRect(R(x, y, w, h), r, r, paint(col, a, stroke))


def line(c, x1, y1, x2, y2, col=GOLD, a=1.0, width=2.0):
    if a <= 0.001:
        return
    c.drawLine(x1, y1, x2, y2, paint(col, a, width))


def circle(c, x, y, r, col, a=1.0, stroke=0.0):
    if a <= 0.001 or r <= 0:
        return
    c.drawCircle(x, y, r, paint(col, a, stroke))


@lru_cache(None)
def font(face, size):
    name, weight = FACES[face]
    tf = sk.FontMgr.RefDefault().matchFamilyStyle(
        name, sk.FontStyle(weight, 5, sk.FontStyle.kUpright_Slant)
    )
    if tf is None:
        raise RuntimeError(f"Font not found: {name}")
    f = sk.Font(tf, size)
    f.setSubpixel(True)
    f.setHinting(sk.FontHinting.kNone)
    return f


def label(c, text, x, y, size, face="cn", color=IVORY, a=1.0, align=0.0):
    if a <= 0.001 or not text:
        return 0.0
    f = font(face, size)
    rect = sk.Rect()
    w = f.measureText(text, bounds=rect)
    c.drawString(text, x - align * w, y - rect.centerY(), f, paint(color, a))
    return w


@lru_cache(None)
def get_svg_icon(name, px=96):
    svg_bytes = SVG_ICONS[name].encode("utf-8")
    dom = sk.SVGDOM.MakeFromStream(sk.MemoryStream(svg_bytes))
    surf = sk.Surface(px, px)
    canvas = surf.getCanvas()
    canvas.clear(0x00000000)
    dom.setContainerSize(sk.Size(px, px))
    dom.render(canvas)
    return surf.makeImageSnapshot().withDefaultMipmaps()


def draw_icon_badge(c, name, cx, cy, sz, a=1.0, plate=True, plate_col=CARD_BG, border_col=BEZEL_RIM):
    if a <= 0.001:
        return
    if plate:
        r = sz * 0.78
        box(c, cx - r, cy - r, r * 2, r * 2, r * 0.48, plate_col, a * 0.94)
        box(c, cx - r, cy - r, r * 2, r * 2, r * 0.48, border_col, a * 0.52, 1.4)
    im = get_svg_icon(name, 96)
    c.drawImageRect(im, R(cx - sz / 2.0, cy - sz / 2.0, sz, sz), SAMPLING, paint(IVORY, a))


def draw_icon_row(c, names, cx, cy, sz=28, gap=22, lt=2.0, a=1.0, plate=True):
    """Draw a horizontally centered row of crisp pure vector icons (no verbose labels)."""
    step = (sz * 1.56 if plate else sz) + gap
    total = step * len(names) - gap
    x0 = cx - total / 2.0 + (sz * 0.78 if plate else sz / 2.0)
    for i, name in enumerate(names):
        p = out4(lt, 0.10 + i * 0.16, 0.48)
        draw_icon_badge(c, name, x0 + i * step, cy + 8.0 * (1.0 - p), sz, a * p, plate=plate)


@lru_cache(None)
def get_icon_img():
    if ICON_DARK.exists():
        return sk.Image.MakeFromEncoded(sk.Data.MakeFromFileName(str(ICON_DARK))).withDefaultMipmaps()
    return None


@lru_cache(None)
def backdrop_image():
    y, x = np.mgrid[0:H, 0:W]
    glow = np.exp(-(((x - W * 0.5) ** 2) / 440000.0 + ((y - H * 0.52) ** 2) / 320000.0))
    base = np.array([17.0, 15.0, 13.0])
    warm = np.array([34.0, 23.0, 13.0])
    rgb = base + glow[:, :, None] * warm
    rgb += np.random.default_rng(109).normal(size=(H, W, 1)) * 1.0
    rgb = np.clip(rgb, 0, 255)
    rgba = np.dstack((rgb, np.full((H, W), 255.0))).astype(np.uint8)
    return sk.Image.fromarray(rgba, sk.kRGBA_8888_ColorType)


@lru_cache(None)
def staff_paths():
    paths = []
    for i in range(5):
        pts = []
        for x in range(-500, W + 500, 14):
            d = x * 0.0036 + i * 0.045
            v = (i - 2) * 16.0 + 92.0 * math.sin(d) + 34.0 * math.cos(d * 0.62)
            pts.append((x, v))
        paths.append(sk.Path.Polygon(pts, False))
    return paths


def draw_stage(c, t):
    c.drawImage(backdrop_image(), 0, 0)
    c.save()
    c.translate(210.0 * math.sin(t * 0.085), 545.0)
    for i, path in enumerate(staff_paths()):
        c.drawPath(path, paint(GOLD, 0.12 if i in (0, 4) else 0.08, 1.3))
    c.restore()


def draw_chrome(c, t, act_idx):
    """Minimal top brand mark + active chapter tag + 7-segment progress bar."""
    if act_idx < 0:
        return
    a = in_out(t, 6.6, 220.6, 0.55, 0.55)
    if a <= 0.001:
        return

    icon = get_icon_img()
    if icon is not None:
        c.drawImageRect(icon, R(54, 28, 34, 34), SAMPLING, paint(IVORY, a * 0.95))
    label(c, "Mov.", 98, 45, 33, "serif", IVORY, a * 0.96, 0.0)
    line(c, 188, 30, 188, 60, GOLD, a * 0.38, 1.6)

    t0, t1, num_s, name_s = ACT_RANGES[act_idx]
    act_a = in_out(t, t0, t1, 0.45, 0.35)
    label(c, num_s, 206, 45, 19, "cap", GOLD, a * act_a, 0.0)
    label(c, name_s, 240, 45, 22, "heavy", IVORY, a * act_a * 0.95, 0.0)

    seg_w, gap = 32, 7
    n_acts = len(ACT_RANGES)
    start_x = W - 54 - (n_acts * seg_w + (n_acts - 1) * gap)
    by = 43
    for i, (s0, s1, _, _) in enumerate(ACT_RANGES):
        bx = start_x + i * (seg_w + gap)
        box(c, bx, by, seg_w, 5, 2.5, IVORY, a * 0.18)
        if t >= s1:
            box(c, bx, by, seg_w, 5, 2.5, GOLD, a * 0.72)
        elif t >= s0:
            prog = clamp((t - s0) / (s1 - s0))
            box(c, bx, by, max(5.0, seg_w * prog), 5, 2.5, GOLD, a * 0.98)


def rect_pt(rx, ry, rw, rh, nx, ny):
    return (rx + nx * rw, ry + ny * rh)


def draw_phone_at(c, phone_img, x, y, w, h, radius=SCR_R, bezel=BEZEL, alpha=1.0, scale=1.0):
    if alpha <= 0.001 or phone_img is None:
        return
    cx = x + w / 2.0
    cy = y + h / 2.0
    c.save()
    c.translate(cx, cy)
    if scale != 1.0:
        c.scale(scale, scale)
    c.translate(-w / 2.0, -h / 2.0)

    for i in range(6):
        s = 6.5 * i
        box(
            c, -bezel - s, -bezel + 14 - s * 0.5,
            w + 2 * bezel + 2 * s, h + 2 * bezel + 2 * s,
            radius + bezel + s, 0xFF000000, alpha * 0.055,
        )

    btn_scale = h / SCR_H
    box(c, w + bezel - 1, 180 * btn_scale, 3.5, 62 * btn_scale, 2, BEZEL_RIM, alpha * 0.8)
    box(c, w + bezel - 1, 266 * btn_scale, 3.5, 108 * btn_scale, 2, BEZEL_RIM, alpha * 0.8)

    box(c, -bezel, -bezel, w + 2 * bezel, h + 2 * bezel, radius + bezel - 2, PHONE_BODY, alpha)
    box(c, -bezel, -bezel, w + 2 * bezel, h + 2 * bezel, radius + bezel - 2, BEZEL_RIM, alpha * 0.75, 1.6)

    c.save()
    c.clipRRect(sk.RRect.MakeRectXY(R(0, 0, w, h), radius, radius), doAntiAlias=True)
    c.drawImageRect(phone_img, R(0, 0, w, h), SAMPLING, paint(IVORY, alpha))
    box(c, 0.5, 0.5, w - 1, h - 1, radius, IVORY, alpha * 0.14, 1.2)
    c.restore()
    c.restore()


def draw_phone(c, phone_img, alpha=1.0, dy=0.0, scale=1.0):
    draw_phone_at(c, phone_img, SCR_X, SCR_Y + dy, SCR_W, SCR_H, SCR_R, BEZEL, alpha, scale)


def draw_desktop_at(c, desk_img, x, y, w, h, radius=DESK_R, alpha=1.0, scale=1.0):
    if alpha <= 0.001 or desk_img is None:
        return
    cx = x + w / 2.0
    cy = y + h / 2.0
    c.save()
    c.translate(cx, cy)
    if scale != 1.0:
        c.scale(scale, scale)
    c.translate(-w / 2.0, -h / 2.0)

    for i in range(6):
        s = 7.5 * i
        box(c, -s, 14 - s * 0.4, w + 2 * s, h + 2 * s, radius + s, 0xFF000000, alpha * 0.055)

    box(c, -3, -3, w + 6, h + 6, radius + 3, PHONE_BODY, alpha)
    box(c, -3, -3, w + 6, h + 6, radius + 3, BEZEL_RIM, alpha * 0.72, 1.5)

    c.save()
    c.clipRRect(sk.RRect.MakeRectXY(R(0, 0, w, h), radius, radius), doAntiAlias=True)
    c.drawImageRect(desk_img, R(0, 0, w, h), SAMPLING, paint(IVORY, alpha))
    box(c, 0.5, 0.5, w - 1, h - 1, radius, IVORY, alpha * 0.14, 1.2)
    c.restore()
    c.restore()


def draw_spotlight_in(c, rx, ry, rw, rh, nx1, ny1, nx2, ny2, a, color=GOLD, radius=12):
    if a <= 0.001:
        return
    x1, y1 = rect_pt(rx, ry, rw, rh, nx1, ny1)
    x2, y2 = rect_pt(rx, ry, rw, rh, nx2, ny2)
    w, h = x2 - x1, y2 - y1
    box(c, x1 - 3, y1 - 3, w + 6, h + 6, radius + 3, color, a * 0.15, 4.2)
    box(c, x1, y1, w, h, radius, color, a * 0.08)
    box(c, x1, y1, w, h, radius, color, a * 0.90, 2.2)


def draw_tap_in(c, t, at, rx, ry, rw, rh, nx, ny, color=GOLD):
    u = t - at
    if not (-0.32 < u < 0.78):
        return
    px, py = rect_pt(rx, ry, rw, rh, nx, ny)
    press = out4(u, -0.32, 0.30) * (1.0 - smooth(u, 0.10, 0.26))
    circle(c, px, py, 24.0 - 8.0 * smooth(u, -0.15, 0.15), color, 0.40 * press)
    circle(c, px, py, 10.5 - 3.0 * smooth(u, -0.15, 0.15), IVORY, 0.90 * press)
    if u >= 0.0:
        ring = out4(u, 0.0, 0.74)
        circle(c, px, py, 14.0 + 44.0 * ring, color, (1.0 - u / 0.78) ** 1.8 * 0.92, 2.8)


def draw_tap(c, t, at, nx, ny, color=GOLD):
    draw_tap_in(c, t, at, SCR_X, SCR_Y, SCR_W, SCR_H, nx, ny, color)


def draw_swipe(c, t, start, dur, direction, text_hint, color=GOLD):
    u = (t - start) / dur
    if u <= 0.0 or u >= 1.0:
        return
    env = math.sin(u * math.pi) ** 0.7
    prog = smooth(t, start, dur * 0.85)
    y = SCR_Y + SCR_H * 0.50
    if direction == "left":
        x0, x1 = SCR_X + SCR_W * 0.82, SCR_X + SCR_W * 0.20
    else:
        x0, x1 = SCR_X + SCR_W * 0.18, SCR_X + SCR_W * 0.80
    xc = x0 + (x1 - x0) * prog

    line(c, x0, y, xc, y, color, 0.55 * env, 4.5)
    circle(c, xc, y, 22.0, color, 0.34 * env)
    circle(c, xc, y, 10.0, IVORY, 0.95 * env)

    pw = 166
    px = SCR_X + (SCR_W - pw) / 2.0
    py = y - 66
    box(c, px - 2, py + 4, pw + 4, 42, 21, 0xFF000000, 0.45 * env)
    box(c, px, py, pw, 40, 20, CARD_BG_DARK, 0.94 * env)
    box(c, px, py, pw, 40, 20, color, 0.85 * env, 1.6)
    label(c, text_hint, px + pw / 2.0, py + 20, 18, "heavy", color, env, 0.5)


def draw_leader(c, x_target, y_target, x_card, y_card, progress, a, color=GOLD):
    if a <= 0.001 or progress <= 0.001:
        return
    side = -1 if x_card < x_target else 1
    knee_x = x_target + side * min(40.0, abs(x_card - x_target) * 0.45)

    circle(c, x_target, y_target, 8.5, color, a * 0.26)
    circle(c, x_target, y_target, 4.5, color, a * 0.95)

    pts = [(x_target, y_target), (knee_x, y_card), (x_card, y_card)]
    segs = [
        math.hypot(pts[1][0] - pts[0][0], pts[1][1] - pts[0][1]),
        math.hypot(pts[2][0] - pts[1][0], pts[2][1] - pts[1][1]),
    ]
    total = segs[0] + segs[1]
    if total < 1.0:
        return
    rem = total * clamp(progress)
    for (p0, p1), slen in zip([(pts[0], pts[1]), (pts[1], pts[2])], segs):
        if rem <= 0:
            break
        frac = min(1.0, rem / max(slen, 1e-6))
        ex = p0[0] + (p1[0] - p0[0]) * frac
        ey = p0[1] + (p1[1] - p0[1]) * frac
        line(c, p0[0], p0[1], ex, ey, color, a * 0.85, 2.0)
        rem -= slen

    if progress > 0.85:
        ea = clamp((progress - 0.85) / 0.15) * a
        circle(c, x_card, y_card, 3.8, color, ea * 0.95)


def draw_callout(
    c, t, t0, t1, side, y_center, title_s, sub_s="",
    anchor_norm=None, spotlight_rect=None, accent=GOLD,
    card_h=None, visual_fn=None, target_rect=None, card_w=432,
):
    """Minimal, airy floating callout card with short headline and optional icon micro-widget."""
    if t < t0 or t > t1:
        return
    a = in_out(t, t0, t1, 0.52, 0.46)
    if a <= 0.001:
        return

    if card_h is None:
        if visual_fn is not None and sub_s:
            card_h = 152
        elif visual_fn is not None:
            card_h = 128
        elif sub_s:
            card_h = 112
        else:
            card_h = 78

    enter = out4(t, t0, 0.56)
    line_prog = out4(t, t0 + 0.08, 0.48)
    rx, ry, rw, rh = target_rect if target_rect is not None else (SCR_X, SCR_Y, SCR_W, SCR_H)

    if spotlight_rect is not None:
        draw_spotlight_in(c, rx, ry, rw, rh, *spotlight_rect, a, accent)

    if side == "left":
        card_x = 58 - 20 * (1.0 - enter)
        anchor_x_card = card_x + card_w
    else:
        card_x = W - 58 - card_w + 20 * (1.0 - enter)
        anchor_x_card = card_x

    card_y = y_center - card_h / 2.0

    if anchor_norm is not None:
        ax_target, ay_target = rect_pt(rx, ry, rw, rh, anchor_norm[0], anchor_norm[1])
        draw_leader(c, ax_target, ay_target, anchor_x_card, y_center, line_prog, a, accent)

    box(c, card_x - 3, card_y + 8, card_w + 6, card_h + 6, 22, 0xFF000000, a * 0.28)
    box(c, card_x, card_y, card_w, card_h, 20, CARD_BG, a * 0.94)
    box(c, card_x, card_y, card_w, card_h, 20, accent, a * 0.36, 1.5)

    bar_x = card_x + (card_w - 5 if side == "left" else 0)
    c.save()
    c.clipRRect(sk.RRect.MakeRectXY(R(card_x, card_y, card_w, card_h), 20, 20), doAntiAlias=True)
    box(c, bar_x, card_y, 5, card_h, 0, accent, a * 0.90)
    c.restore()

    tx = card_x + 26
    if sub_s:
        title_y = card_y + 38
        sub_y = card_y + 76
        label(c, title_s, tx, title_y, 29, "heavy", IVORY, a, 0.0)
        label(c, sub_s, tx, sub_y, 18, "cn", SOFT, a * 0.90, 0.0)
        vis_y = card_y + 100
    elif visual_fn is not None:
        label(c, title_s, tx, card_y + 38, 29, "heavy", IVORY, a, 0.0)
        vis_y = card_y + 68
    else:
        label(c, title_s, tx, card_y + card_h / 2.0, 29, "heavy", IVORY, a, 0.0)
        vis_y = card_y + card_h

    if visual_fn is not None:
        visual_fn(c, tx, vis_y, card_w - 52, t - t0, a)


def draw_bottom_banner(c, t, t0, t1, title_s, sub_s, accent=GOLD, icons=()):
    """Clean minimal bottom banner for dual-device sync scenes."""
    if t < t0 or t > t1:
        return
    a = in_out(t, t0, t1, 0.52, 0.46)
    if a <= 0.001:
        return
    enter = out4(t, t0, 0.56)
    bw, bh = 1360, 96
    bx = (W - bw) / 2.0
    by = 772 + 16 * (1.0 - enter)

    box(c, bx - 4, by + 8, bw + 8, bh + 6, 22, 0xFF000000, a * 0.30)
    box(c, bx, by, bw, bh, 20, CARD_BG, a * 0.95)
    box(c, bx, by, bw, bh, 20, accent, a * 0.38, 1.5)

    c.save()
    c.clipRRect(sk.RRect.MakeRectXY(R(bx, by, bw, bh), 20, 20), doAntiAlias=True)
    box(c, bx, by, 6, bh, 0, accent, a * 0.94)
    c.restore()

    label(c, title_s, bx + 32, by + 34, 28, "heavy", IVORY, a, 0.0)
    label(c, sub_s, bx + 32, by + 68, 18, "cn", SOFT, a * 0.92, 0.0)

    if icons:
        step = 52
        rx = bx + bw - 38
        for name in reversed(icons):
            draw_icon_badge(c, name, rx, by + bh / 2.0, 24, a, plate=True, plate_col=CARD_BG_DARK)
            rx -= step


# --- Crisp Micro-Visuals (Icons & Minimal Graphics, Zero Jargon) ---

def vis_music_filter(c, x, y, w, lt, a):
    f = smooth(lt, 0.70, 0.90)
    for i, text in enumerate(("生活", "游戏")):
        px = x + i * 82
        pa = a * (0.95 - 0.58 * f)
        box(c, px, y, 72, 34, 17, IVORY, pa * 0.08)
        box(c, px, y, 72, 34, 17, MUTED, pa * 0.55, 1.2)
        label(c, text, px + 36, y + 17, 15, "cn", MUTED, pa, 0.5)
        if f > 0.05:
            line(c, px + 12, y + 17, px + 12 + 48 * f, y + 17, CORAL, a * 0.85 * f, 2.2)
    mx = x + 174
    mw = 122
    fg = INK if f > 0.5 else GOLD
    box(c, mx, y, mw, 34, 17, GOLD, a * (0.18 + 0.78 * f))
    box(c, mx, y, mw, 34, 17, GOLD, a * 0.95, 1.4)
    label(c, "音乐区", mx + 52, y + 17, 16, "heavy", fg, a, 0.5)
    cx, cy = mx + 98, y + 17
    line(c, cx - 5.0, cy + 0.5, cx - 1.2, cy + 4.2, fg, a, 2.2)
    line(c, cx - 1.2, cy + 4.2, cx + 5.5, cy - 4.2, fg, a, 2.2)


def vis_equalizer(c, x, y, w, lt, a):
    box(c, x, y, 168, 34, 17, GOLD, a * 0.16)
    box(c, x, y, 168, 34, 17, GOLD, a * 0.68, 1.3)
    for i in range(5):
        h = 6 + 14 * (math.sin(lt * 5.2 + i * 1.4) ** 2)
        bx = x + 22 + i * 7.5
        line(c, bx, y + 17 - h / 2, bx, y + 17 + h / 2, GOLD, a, 3.0)
    label(c, "卡片内直听", x + 66, y + 17, 15, "heavy", GOLD, a, 0.0)


def vis_clean_morph(c, x, y, w, lt, a):
    f = smooth(lt, 0.80, 0.85)
    box(c, x, y, 118, 34, 10, IVORY, a * 0.07)
    label(c, "P13_合集", x + 59, y + 17, 14, "cn", MUTED, a * (0.90 - 0.35 * f), 0.5)
    label(c, "→", x + 134, y + 17, 18, "heavy", GOLD, a, 0.5)
    box(c, x + 150, y, 198, 34, 10, GOLD, a * (0.14 + 0.18 * f))
    box(c, x + 150, y, 198, 34, 10, GOLD, a * (0.50 + 0.45 * f), 1.4)
    label(c, "Op.13 《冬日之梦》", x + 249, y + 17, 15, "heavy", IVORY, a * (0.68 + 0.32 * f), 0.5)


def vis_source_icons(c, x, y, w, lt, a, names=("bilibili", "netease", "youtube")):
    """Pure multi-platform music source icons (no redundant text)."""
    step = 56
    for i, name in enumerate(names):
        p = out4(lt, 0.12 + i * 0.16, 0.46)
        draw_icon_badge(
            c, name, x + 22 + i * step, y + 18 + 6.0 * (1.0 - p), 24, a * p,
            plate=True, plate_col=CARD_BG_DARK,
        )


def vis_source_icons_4(c, x, y, w, lt, a):
    vis_source_icons(c, x, y, w, lt, a, names=("local", "bilibili", "netease", "youtube"))


def vis_desktop_os_icons(c, x, y, w, lt, a):
    """Pure Desktop OS icons (Windows / macOS / Linux — icons only)."""
    names = ("windows", "macos", "linux")
    step = 56
    for i, name in enumerate(names):
        p = out4(lt, 0.12 + i * 0.16, 0.46)
        draw_icon_badge(
            c, name, x + 22 + i * step, y + 18 + 6.0 * (1.0 - p), 24, a * p,
            plate=True, plate_col=CARD_BG_DARK,
        )


def draw_cloud_vector(c, cx, cy, scale, col, a):
    if a <= 0.001:
        return
    p = paint(col, a, 2.4 * scale)
    c.save()
    c.translate(cx, cy)
    c.scale(scale, scale)
    path = sk.Path()
    path.moveTo(-16, 10)
    path.lineTo(15, 10)
    path.cubicTo(23, 10, 26, 2, 21, -3)
    path.cubicTo(19, -5, 16, -6, 14, -6)
    path.cubicTo(13, -15, 4, -20, -4, -17)
    path.cubicTo(-10, -15, -13, -10, -14, -5)
    path.cubicTo(-22, -4, -25, 4, -20, 9)
    path.cubicTo(-19, 10, -17, 10, -16, 10)
    path.close()
    c.drawPath(path, p)
    c.restore()


def draw_sync_bridge(c, t, t_start, t_end, burst_t):
    """Animated cloud-sync bridge connecting Phone (left) and Desktop (right)."""
    a = in_out(t, t_start, t_end, 0.55, 0.45)
    if a <= 0.001:
        return
    x_left = SYNC_PH_X + SYNC_PH_W + SYNC_PH_BEZEL + 14
    x_right = SYNC_DK_X - 16
    cx = (x_left + x_right) / 2.0
    cy = 430.0

    burst = math.exp(-((t - (burst_t + 0.65)) ** 2) / 0.55)
    circle(c, cx, cy, 72.0 + 18.0 * burst, GOLD, a * (0.08 + 0.14 * burst))
    circle(c, cx, cy, 46.0 + 8.0 * burst, GOLD, a * (0.14 + 0.16 * burst))

    top_path = sk.Path()
    top_path.moveTo(x_left, cy - 16)
    top_path.quadTo(cx, cy - 66, x_right, cy - 16)
    bot_path = sk.Path()
    bot_path.moveTo(x_right, cy + 16)
    bot_path.quadTo(cx, cy + 66, x_left, cy + 16)
    c.drawPath(top_path, paint(GOLD, a * (0.30 + 0.36 * burst), 2.2))
    c.drawPath(bot_path, paint(BLUE, a * 0.26, 2.0))

    def quad_pt(p0, p1, p2, u):
        om = 1.0 - u
        return (
            om * om * p0[0] + 2 * om * u * p1[0] + u * u * p2[0],
            om * om * p0[1] + 2 * om * u * p1[1] + u * u * p2[1],
        )

    for k in range(3):
        u = (t * 0.38 + k / 3.0) % 1.0
        px, py = quad_pt((x_left, cy - 16), (cx, cy - 66), (x_right, cy - 16), u)
        pa = math.sin(u * math.pi) * a
        circle(c, px, py, 9.5 + 3.0 * burst, GOLD, pa * 0.30)
        circle(c, px, py, 4.5 + 1.2 * burst, IVORY, pa * 0.94)

    for k in range(2):
        u = (t * 0.32 + k / 2.0 + 0.2) % 1.0
        px, py = quad_pt((x_right, cy + 16), (cx, cy + 66), (x_left, cy + 16), u)
        pa = math.sin(u * math.pi) * a
        circle(c, px, py, 8.0, BLUE, pa * 0.26)
        circle(c, px, py, 3.8, BLUE, pa * 0.90)

    bu = (t - burst_t) / 1.35
    if 0.0 <= bu <= 1.0:
        px, py = quad_pt((x_left, cy - 16), (cx, cy - 66), (x_right, cy - 16), bu)
        ba = math.sin(bu * math.pi) ** 0.5 * a
        circle(c, px, py, 20.0, GOLD, ba * 0.34)
        circle(c, px, py, 8.0, IVORY, ba)

    box(c, cx - 44, cy - 44, 88, 88, 44, CARD_BG_DARK, a * 0.96)
    box(c, cx - 44, cy - 44, 88, 88, 44, GOLD, a * (0.70 + 0.28 * burst), 2.2)
    draw_cloud_vector(c, cx, cy + 2, 1.15, GOLD, a)

    box(c, cx - 72, cy + 68, 144, 34, 17, CARD_BG, a * 0.92)
    box(c, cx - 72, cy + 68, 144, 34, 17, GOLD, a * 0.55, 1.2)
    label(c, "Mov. 云同步", cx, cy + 85, 15, "heavy", GOLD, a, 0.5)

    # Pure OS icons above Phone & Desktop instead of verbose text
    draw_icon_badge(c, "android", SYNC_PH_X + SYNC_PH_W / 2.0, SYNC_PH_Y - 28, 22, a, plate=False)
    draw_icon_row(c, ("windows", "macos", "linux"), SYNC_DK_X + SYNC_DK_W / 2.0, SYNC_DK_Y - 28, sz=20, gap=18, lt=2.0, a=a, plate=False)


def draw_centered_lockup(c, y_mid, alpha):
    f = font("serif", 112)
    word_w = f.measureText("Mov.")
    icon_sz = 88
    gap = 22
    total_w = icon_sz + gap + word_w
    x0 = (W - total_w) / 2.0
    icon = get_icon_img()
    if icon is not None:
        c.drawImageRect(icon, R(x0, y_mid - icon_sz / 2.0, icon_sz, icon_sz), SAMPLING, paint(IVORY, alpha))
    label(c, "Mov.", x0 + icon_sz + gap, y_mid, 112, "serif", IVORY, alpha, 0.0)


# --- Scene Renderers ---

def draw_opening(c, t, phone_preview_img):
    """0.0s -> 6.6s: Serene Mov. brand title + pure OS vector icons -> smooth phone rise."""
    exit_p = smooth(t, 5.10, 1.45)
    title_a = out4(t, 0.20, 0.90) * (1.0 - exit_p)

    if title_a > 0.001:
        y_shift = -46.0 * exit_p
        draw_centered_lockup(c, 315 + y_shift, title_a)
        label(
            c, "为古典乐迷打造的跨端播放器", 800, 442 + y_shift,
            40, "title", GOLD, out4(t, 0.65, 0.90) * (1.0 - exit_p), 0.5,
        )
        # Pure OS vector icons (no text list!)
        draw_icon_row(
            c, ("android", "windows", "macos", "linux"),
            800, 548 + y_shift, sz=28, gap=22, lt=max(0.0, t - 1.15), a=1.0 - exit_p, plate=True,
        )

    if exit_p > 0.001 and phone_preview_img is not None:
        rise = out4(t, 5.10, 1.45)
        draw_phone(c, phone_preview_img, alpha=rise, dy=150.0 * (1.0 - rise), scale=0.95 + 0.05 * rise)


def draw_act1_annotations(c, t):
    """Act 01 (6.6s -> 34.6s): Home music-zone feed, single-UP filter, reposts."""
    draw_callout(
        c, t, 7.1, 14.5, side="left", y_center=315,
        title_s="只留关注里的音乐区",
        sub_s="自动筛掉非音乐分区动态",
        anchor_norm=(0.03, 0.29),
        spotlight_rect=(0.02, 0.145, 0.98, 0.46),
        accent=GOLD, visual_fn=vis_music_filter,
    )

    draw_tap(c, t, 14.70, 0.77, 0.168)
    draw_tap(c, t, 18.90, 0.42, 0.495)

    in_result = t >= 19.3
    draw_callout(
        c, t, 15.0, 22.8, side="right", y_center=360,
        title_s="只看某位 UP 主",
        sub_s="一键筛选单人投稿",
        anchor_norm=(0.97, 0.495 if not in_result else 0.30),
        spotlight_rect=(0.03, 0.46, 0.97, 0.535) if not in_result else (0.025, 0.20, 0.975, 0.49),
        accent=GOLD,
    )

    draw_tap(c, t, 24.80, 0.44, 0.140)
    draw_callout(
        c, t, 24.4, 34.0, side="left", y_center=255,
        title_s="图文与转发动态",
        sub_s="按音乐相关过滤闲聊",
        anchor_norm=(0.03, 0.175),
        spotlight_rect=(0.03, 0.115, 0.62, 0.225),
        accent=GOLD,
    )
    draw_callout(
        c, t, 26.2, 34.0, side="right", y_center=435,
        title_s="转发视频直接听",
        sub_s="看到好录音，点开即播",
        anchor_norm=(0.97, 0.40),
        spotlight_rect=(0.03, 0.325, 0.97, 0.455),
        accent=GOLD, visual_fn=vis_equalizer,
    )


def draw_act2_annotations(c, t):
    """Act 02 (34.6s -> 64.6s): 48h Multi-P Parts Sheet + Multi-Platform Explore."""
    draw_callout(
        c, t, 35.1, 41.2, side="left", y_center=385,
        title_s="48 小时全集一键展开",
        sub_s="先看全部分 P，不打断播放",
        anchor_norm=(0.03, 0.42),
        spotlight_rect=(0.03, 0.375, 0.97, 0.465),
        accent=GOLD,
    )

    draw_tap(c, t, 40.70, 0.48, 0.42)

    draw_callout(
        c, t, 41.5, 48.3, side="right", y_center=545,
        title_s="81 个分 P 清晰规整",
        sub_s="曲名、编号一目了然，支持内搜",
        anchor_norm=(0.97, 0.61),
        spotlight_rect=(0.03, 0.39, 0.97, 0.92),
        accent=GOLD, visual_fn=vis_clean_morph,
    )

    draw_tap(c, t, 49.10, 0.37, 0.93)
    draw_tap(c, t, 54.80, 0.44, 0.37)

    # Pure source icons for multi-platform search + Smart Lists before search tap
    draw_callout(
        c, t, 50.0, 56.4, side="left", y_center=290,
        title_s="多平台聚合搜索",
        anchor_norm=(0.03, 0.245),
        spotlight_rect=(0.03, 0.215, 0.97, 0.275),
        accent=GOLD, visual_fn=vis_source_icons,
    )
    draw_callout(
        c, t, 50.6, 55.2, side="right", y_center=585,
        title_s="491 个智能歌单",
        sub_s="按作曲家、演奏者与作品归类",
        anchor_norm=(0.97, 0.62),
        spotlight_rect=(0.03, 0.42, 0.97, 0.80),
        accent=GOLD,
    )
    draw_callout(
        c, t, 56.6, 63.8, side="right", y_center=490,
        title_s="一次搜索直达全网",
        sub_s="按平台分栏呈现，不混排",
        anchor_norm=(0.97, 0.52),
        spotlight_rect=(0.03, 0.34, 0.97, 0.82),
        accent=GOLD,
    )


def draw_act3_annotations(c, t):
    """Act 03 (64.6s -> 89.6s): Three-Page Classical Player."""
    draw_callout(
        c, t, 65.2, 72.8, side="left", y_center=530,
        title_s="专注古典播放页",
        sub_s="封面居中，曲目信息清晰克制",
        anchor_norm=(0.03, 0.58),
        spotlight_rect=(0.05, 0.51, 0.95, 0.65),
        accent=GOLD,
    )

    draw_swipe(c, t, 73.15, 1.15, "left", "← 左滑 · 队列", GOLD)

    draw_callout(
        c, t, 74.5, 82.6, side="right", y_center=260,
        title_s="按作品分组的队列",
        sub_s="整套多 P 顺序归组，支持折叠",
        anchor_norm=(0.97, 0.105),
        spotlight_rect=(0.03, 0.055, 0.97, 0.125),
        accent=GOLD,
    )
    draw_callout(
        c, t, 76.2, 82.6, side="left", y_center=510,
        title_s="360 个分 P 井然有序",
        sub_s="一键定位当前乐章",
        anchor_norm=(0.03, 0.46),
        spotlight_rect=(0.03, 0.14, 0.97, 0.82),
        accent=GOLD,
    )

    draw_swipe(c, t, 84.70, 1.15, "right", "右滑 · 评论 →", BLUE)

    draw_callout(
        c, t, 86.0, 89.3, side="left", y_center=270,
        title_s="右滑看原稿与评论",
        sub_s="不跳出播放页，直接看简介与乐评",
        anchor_norm=(0.03, 0.22),
        spotlight_rect=(0.03, 0.06, 0.97, 0.56),
        accent=BLUE,
    )


def draw_act4_annotations(c, t):
    """Act 04 (89.6s -> 114.6s): Unified Library & Listening Stats."""
    draw_tap(c, t, 93.70, 0.50, 0.172)
    draw_tap(c, t, 97.40, 0.18, 0.172)
    draw_tap(c, t, 98.80, 0.46, 0.55)

    draw_callout(
        c, t, 90.2, 98.0, side="left", y_center=275,
        title_s="多来源统一媒体库",
        anchor_norm=(0.03, 0.172),
        spotlight_rect=(0.04, 0.145, 0.96, 0.20),
        accent=GOLD, visual_fn=vis_source_icons_4,
    )
    draw_callout(
        c, t, 98.5, 102.2, side="right", y_center=520,
        title_s="跨来源统一歌单",
        sub_s="在线收藏与本地录音共存",
        anchor_norm=(0.97, 0.56),
        spotlight_rect=(0.03, 0.22, 0.97, 0.80),
        accent=GOLD,
    )

    draw_tap(c, t, 102.50, 0.93, 0.095)
    draw_tap(c, t, 108.40, 0.30, 0.57)

    draw_callout(
        c, t, 103.5, 114.0, side="left", y_center=305,
        title_s="按真实时长统计",
        sub_s="长篇交响曲不再被短曲淹没",
        anchor_norm=(0.03, 0.285),
        spotlight_rect=(0.03, 0.225, 0.97, 0.34),
        accent=GOLD,
    )
    draw_callout(
        c, t, 108.8, 114.0, side="right", y_center=580,
        title_s="按作曲家与作品回顾",
        sub_s="清晰记录每一段聆听旅程",
        anchor_norm=(0.97, 0.64),
        spotlight_rect=(0.03, 0.54, 0.97, 0.82),
        accent=GOLD,
    )


def draw_act5_efficiency(c, t):
    """Act 05 (114.6s -> 130.6s): Real-device efficiency showcase (zero tech jargon!)."""
    a = in_out(t, 114.6, 130.6, 0.70, 0.65)
    if a <= 0.001:
        return
    lt = t - 114.6
    y_rise = 24.0 * (1.0 - out4(lt, 0.0, 0.75))

    # Centered serene headline
    label(c, "更轻，更省电", 800, 168 + y_rise, 54, "title", IVORY, a, 0.5)
    label(c, "同曲熄屏连播真机实测 · 对比 B 站官方", 800, 224 + y_rise, 21, "cn", SOFT, a * 0.88, 0.5)

    # Main comparison panel
    px, py, pw, ph = 200, 272 + y_rise, 1200, 496
    box(c, px - 4, py + 10, pw + 8, ph + 8, 28, 0xFF000000, a * 0.30)
    box(c, px, py, pw, ph, 26, CARD_BG, a * 0.94)
    box(c, px, py, pw, ph, 26, GOLD, a * 0.30, 1.5)

    metrics = [
        (
            "冷启动速度", "快 2.5×",
            "Mov.", 338 / 848.0, "338 ms",
            "B 站官方", 1.0, "848 ms",
        ),
        (
            "熄屏连播耗电", "省电 37%",
            "Mov.", 78.9 / 124.5, "78.9 mAh/h",
            "B 站 · 听视频", 1.0, "124.5 mAh/h",
        ),
        (
            "退后台常驻内存", "低 7.8× · 不易杀后台",
            "Mov.", 104.0 / 814.0, "104 MB",
            "B 站官方", 1.0, "814 MB",
        ),
    ]

    bar_x = px + 210
    bar_max_w = 740

    for idx, (title_m, badge_s, l1, f1, v1, l2, f2, v2) in enumerate(metrics):
        row_y = py + 50 + idx * 148
        ra = out4(lt, 0.45 + idx * 0.55, 0.65) * a
        grow = out4(lt, 0.70 + idx * 0.55, 1.15)
        if ra <= 0.001:
            continue

        # Row title + gold highlight badge
        label(c, title_m, px + 44, row_y, 24, "heavy", IVORY, ra, 0.0)
        bf = font("heavy", 16)
        bw_pill = bf.measureText(badge_s) + 32
        bx_pill = px + pw - 44 - bw_pill
        box(c, bx_pill, row_y - 17, bw_pill, 34, 17, GOLD, ra * 0.18)
        box(c, bx_pill, row_y - 17, bw_pill, 34, 17, GOLD, ra * 0.78, 1.3)
        label(c, badge_s, bx_pill + bw_pill / 2.0, row_y, 16, "heavy", GOLD, ra, 0.5)

        # Bar 1: Mov. (luminous Gold)
        b1y = row_y + 34
        label(c, l1, px + 44, b1y + 11, 18, "heavy", GOLD, ra, 0.0)
        box(c, bar_x, b1y, bar_max_w, 22, 11, IVORY, ra * 0.06)
        w1 = max(22.0, bar_max_w * f1 * grow)
        box(c, bar_x, b1y, w1, 22, 11, GOLD, ra * 0.96)
        label(c, v1, bar_x + bar_max_w + 22, b1y + 11, 19, "cap", GOLD, ra, 0.0)

        # Bar 2: Bilibili official (muted neutral)
        b2y = row_y + 68
        label(c, l2, px + 44, b2y + 11, 17, "cn", MUTED, ra * 0.92, 0.0)
        box(c, bar_x, b2y, bar_max_w, 22, 11, IVORY, ra * 0.06)
        w2 = max(22.0, bar_max_w * f2 * grow)
        box(c, bar_x, b2y, w2, 22, 11, MUTED, ra * 0.42)
        label(c, v2, bar_x + bar_max_w + 22, b2y + 11, 18, "cap", SOFT, ra * 0.82, 0.0)

        if idx < 2:
            line(c, px + 44, row_y + 116, px + pw - 44, row_y + 116, IVORY, ra * 0.08, 1.0)

    # Subtle bottom summary note
    label(
        c, "播放中后台总内存 205 MB vs 1,130 MB · 长时熄屏听古典更安心",
        800, 814, 18, "cn", SOFT, out4(lt, 2.2, 0.8) * a * 0.82, 0.5,
    )


def draw_act6_desktop_annotations(c, t):
    """Act 06 (130.6s -> 198.6s): Complete unhurried tour of EVERY Mov. Desktop page."""
    drect = (DESK_X, DESK_Y, DESK_W, DESK_H)

    # 6A: 首页 (130.6 -> 139.6)
    draw_callout(
        c, t, 131.2, 139.2, side="right", y_center=420,
        title_s="桌面端 · 首页",
        sub_s="追更、续播与歌单同屏呈现",
        anchor_norm=(0.95, 0.34),
        spotlight_rect=(0.16, 0.10, 0.98, 0.88),
        accent=GOLD, visual_fn=vis_desktop_os_icons,
        target_rect=drect, card_w=432,
    )

    # 6B: 探索 (139.6 -> 150.6) — bilingual search expansion!
    draw_tap_in(c, t, 139.60, *drect, 0.063, 0.152, GOLD)
    draw_tap_in(c, t, 141.70, *drect, 0.223, 0.370, GOLD)
    draw_callout(
        c, t, 140.2, 150.2, side="right", y_center=410,
        title_s="桌面端 · 探索",
        sub_s="中英双语自动扩展检索",
        anchor_norm=(0.95, 0.36),
        spotlight_rect=(0.16, 0.24, 0.97, 0.88),
        accent=GOLD, visual_fn=vis_source_icons,
        target_rect=drect, card_w=432,
    )

    # 6C: 媒体库 (150.6 -> 158.6)
    draw_tap_in(c, t, 150.60, *drect, 0.063, 0.200, GOLD)
    draw_callout(
        c, t, 151.2, 158.2, side="right", y_center=410,
        title_s="桌面端 · 媒体库",
        sub_s="本地歌单与多平台收藏合一",
        anchor_norm=(0.95, 0.32),
        spotlight_rect=(0.16, 0.12, 0.97, 0.88),
        accent=GOLD, visual_fn=vis_source_icons_4,
        target_rect=drect, card_w=432,
    )

    # 6D: 智能歌单 (158.6 -> 166.6)
    draw_tap_in(c, t, 158.60, *drect, 0.063, 0.292, GOLD)
    draw_callout(
        c, t, 159.2, 166.2, side="right", y_center=420,
        title_s="桌面端 · 智能歌单",
        sub_s="378 个专题按作曲家与作品归类",
        anchor_norm=(0.95, 0.38),
        spotlight_rect=(0.16, 0.18, 0.97, 0.88),
        accent=GOLD, target_rect=drect, card_w=432,
    )

    # 6E: 最近播放 (166.6 -> 174.6)
    draw_tap_in(c, t, 166.60, *drect, 0.063, 0.340, GOLD)
    draw_callout(
        c, t, 167.2, 174.2, side="right", y_center=420,
        title_s="桌面端 · 最近播放",
        sub_s="精确记忆续播进度，随时接上",
        anchor_norm=(0.95, 0.36),
        spotlight_rect=(0.16, 0.24, 0.97, 0.88),
        accent=GOLD, target_rect=drect, card_w=432,
    )

    # 6F: 播放统计 (174.6 -> 184.6)
    draw_tap_in(c, t, 174.60, *drect, 0.063, 0.387, GOLD)
    draw_callout(
        c, t, 175.2, 184.2, side="right", y_center=420,
        title_s="桌面端 · 播放统计",
        sub_s="按真实时长记录每一部作品",
        anchor_norm=(0.95, 0.40),
        spotlight_rect=(0.16, 0.18, 0.97, 0.88),
        accent=GOLD, target_rect=drect, card_w=432,
    )

    # 6G: 全屏双栏古典播放页 (184.6 -> 198.6)
    draw_tap_in(c, t, 184.60, *drect, 0.963, 0.942, GOLD)
    draw_callout(
        c, t, 185.6, 198.0, side="right", y_center=460,
        title_s="双栏古典播放页",
        sub_s="乐章章节、原稿简介与队列同屏",
        anchor_norm=(0.96, 0.56),
        spotlight_rect=(0.47, 0.12, 0.97, 0.95),
        accent=GOLD, target_rect=drect, card_w=432,
    )


def draw_act7_sync_annotations(c, t):
    """Act 07 (198.6s -> 220.6s): Live Side-by-Side Android <-> Desktop Cloud Sync."""
    prect = (SYNC_PH_X, SYNC_PH_Y, SYNC_PH_W, SYNC_PH_H)
    drect = (SYNC_DK_X, SYNC_DK_Y, SYNC_DK_W, SYNC_DK_H)

    draw_sync_bridge(c, t, 198.9, 220.2, burst_t=202.20)

    # Beat 7A (198.6 -> 209.6): Live Tap Sync on Phone <-> Logged-in Desktop Sync
    a7a = in_out(t, 199.0, 209.2, 0.50, 0.45)
    if a7a > 0.001:
        draw_spotlight_in(c, *prect, 0.04, 0.36, 0.96, 0.74, a7a, GOLD, radius=10)
        pulse_d = 0.76 + 0.24 * math.exp(-((t - 203.5) ** 2) / 0.65)
        draw_spotlight_in(c, *drect, 0.43, 0.29, 0.96, 0.67, a7a * pulse_d, GOLD, radius=12)

    draw_tap_in(c, t, 201.90, *prect, 0.826, 0.650, GOLD)

    draw_bottom_banner(
        c, t, 199.0, 209.2,
        title_s="同账号自动云同步",
        sub_s="手机与电脑登录同一 Mov. 账号，无需繁琐配置",
        accent=GOLD,
        icons=("android", "windows", "macos", "linux"),
    )

    # Beat 7B (209.6 -> 220.6): Matching Playlists & Resume Progress across Phone and Desktop
    a7b = in_out(t, 210.0, 220.0, 0.50, 0.45)
    if a7b > 0.001:
        draw_spotlight_in(c, *prect, 0.03, 0.21, 0.97, 0.78, a7b, GOLD, radius=10)
        draw_spotlight_in(c, *drect, 0.01, 0.45, 0.16, 0.79, a7b, GOLD, radius=10)

    draw_bottom_banner(
        c, t, 210.0, 220.2,
        title_s="歌单、续播与统计两端一致",
        sub_s="手机听到一半，回到电脑无缝接着听",
        accent=GOLD,
        icons=("local", "bilibili", "netease", "youtube"),
    )


def draw_closing(c, t, last_phone_img, last_desk_img):
    """220.6s -> 228.6s: Serene finale aligned with Schnabel's closing E-major chord decay."""
    u = t - 220.6
    out_p = smooth(u, 0.0, 1.15)
    if out_p < 0.99:
        a_out = 1.0 - out_p
        draw_phone_at(
            c, last_phone_img, SYNC_PH_X - 40 * out_p, SYNC_PH_Y + 40 * out_p,
            SYNC_PH_W, SYNC_PH_H, SYNC_PH_R, SYNC_PH_BEZEL, alpha=a_out, scale=1.0 - 0.04 * out_p,
        )
        draw_desktop_at(
            c, last_desk_img, SYNC_DK_X + 40 * out_p, SYNC_DK_Y + 40 * out_p,
            SYNC_DK_W, SYNC_DK_H, SYNC_DK_R, alpha=a_out, scale=1.0 - 0.04 * out_p,
        )

    a = out4(u, 0.70, 1.00)
    if a <= 0.001:
        return
    y_rise = 26.0 * (1.0 - a)

    draw_centered_lockup(c, 252 + y_rise, a)
    label(c, "把古典音乐，放进自己的播放器", 800, 382 + y_rise, 42, "title", IVORY, out4(u, 1.10, 0.95), 0.5)

    # Pure OS Icons row (Android / Windows / macOS / Linux)
    draw_icon_row(
        c, ("android", "windows", "macos", "linux"),
        800, 486 + y_rise, sz=28, gap=24, lt=max(0.0, u - 1.50), a=1.0, plate=True,
    )

    da = out4(u, 2.25, 0.85)
    box(c, 800 - 188, 586, 376, 58, 29, GOLD, da)
    label(c, "mov-download.pages.dev", 800, 615, 24, "cap", INK, da, 0.5)

    label(
        c, "BGM · Beethoven Piano Sonata No. 30, Op. 109 (I) · Artur Schnabel",
        800, 728, 16, "serif", MUTED, da * 0.78, 0.5,
    )


def render_frame(t, phone_img=None, desk_img=None):
    surface = sk.Surface(W, H)
    c = surface.getCanvas()
    draw_stage(c, t)

    if t < 6.6:
        draw_opening(c, t, phone_img)
    elif t < 114.6:
        act_idx = next(i for i, (s0, s1, _, _) in enumerate(ACT_RANGES) if s0 <= t < s1)
        draw_chrome(c, t, act_idx)
        draw_phone(c, phone_img, alpha=1.0)
        if act_idx == 0:
            draw_act1_annotations(c, t)
        elif act_idx == 1:
            draw_act2_annotations(c, t)
        elif act_idx == 2:
            draw_act3_annotations(c, t)
        else:
            draw_act4_annotations(c, t)
    elif t < 130.6:
        draw_chrome(c, t, 4)
        draw_act5_efficiency(c, t)
    elif t < 198.6:
        draw_chrome(c, t, 5)
        enter = out4(t, 130.6, 0.85)
        draw_desktop_at(
            c, desk_img, DESK_X - 40 * (1.0 - enter), DESK_Y, DESK_W, DESK_H,
            DESK_R, alpha=enter, scale=0.96 + 0.04 * enter,
        )
        draw_act6_desktop_annotations(c, t)
    elif t < 220.6:
        draw_chrome(c, t, 6)
        enter = out4(t, 198.6, 0.85)
        draw_phone_at(
            c, phone_img, SYNC_PH_X - 36 * (1.0 - enter), SYNC_PH_Y,
            SYNC_PH_W, SYNC_PH_H, SYNC_PH_R, SYNC_PH_BEZEL, alpha=enter, scale=0.96 + 0.04 * enter,
        )
        draw_desktop_at(
            c, desk_img, SYNC_DK_X + 36 * (1.0 - enter), SYNC_DK_Y,
            SYNC_DK_W, SYNC_DK_H, SYNC_DK_R, alpha=enter, scale=0.96 + 0.04 * enter,
        )
        draw_act7_sync_annotations(c, t)
    else:
        draw_closing(c, t, phone_img, desk_img)

    return surface.makeImageSnapshot().toarray(colorType=sk.kRGBA_8888_ColorType)


# --- Exact Clip Decoding & Mapping ---

def decode_image_as_arr(img_path, target_w, target_h):
    with Image.open(img_path) as im:
        im = im.convert("RGBA").resize((target_w, target_h), Image.Resampling.LANCZOS)
        return np.array(im, dtype=np.uint8)


def decode_clip_range(clip_name, start_s, dur_s, target_w, target_h, speed=1.0):
    out_dur = dur_s / speed
    n_frames = max(1, int(round(out_dur * FPS)))
    src_fps = FPS * speed
    p = CLIPS_DIR / clip_name
    cmd = [
        "ffmpeg", "-v", "error",
        "-ss", f"{start_s:.3f}",
        "-i", str(p),
        "-t", f"{dur_s + 0.30:.3f}",
        "-vf", f"fps={src_fps:.4f},scale={target_w}:{target_h}:flags=lanczos,format=rgba",
        "-f", "rawvideo", "-",
    ]
    raw = subprocess.check_output(cmd)
    frame_bytes = target_w * target_h * 4
    if len(raw) < frame_bytes:
        cmd_fb = [
            "ffmpeg", "-v", "error",
            "-i", str(p),
            "-ss", f"{start_s:.3f}",
            "-t", f"{dur_s + 0.60:.3f}",
            "-vf", f"fps={src_fps:.4f},scale={target_w}:{target_h}:flags=lanczos,format=rgba",
            "-f", "rawvideo", "-",
        ]
        raw = subprocess.check_output(cmd_fb)
    if len(raw) < frame_bytes:
        cmd_last = [
            "ffmpeg", "-v", "error",
            "-sseof", "-1.0",
            "-i", str(p),
            "-vf", f"scale={target_w}:{target_h}:flags=lanczos,format=rgba",
            "-f", "rawvideo", "-",
        ]
        raw = subprocess.check_output(cmd_last)
        if len(raw) >= frame_bytes:
            raw = raw[-frame_bytes:]
    got = len(raw) // frame_bytes
    frames = []
    for i in range(n_frames):
        idx = min(i, max(0, got - 1))
        arr = np.frombuffer(raw[idx * frame_bytes : (idx + 1) * frame_bytes], dtype=np.uint8).reshape(
            target_h, target_w, 4
        )
        frames.append(arr.copy())
    return frames


def decode_single_frame(spec, target_w, target_h):
    clip_name, clip_t = spec
    if clip_name == "__HOME_PNG__":
        arr = decode_image_as_arr(SCOUT_DESK / "01_home.png", target_w, target_h)
        return sk.Image.fromarray(arr, sk.kRGBA_8888_ColorType)
    p = CLIPS_DIR / clip_name
    cmd = [
        "ffmpeg", "-v", "error",
        "-i", str(p),
        "-ss", f"{clip_t:.3f}",
        "-frames:v", "1",
        "-vf", f"scale={target_w}:{target_h}:flags=lanczos,format=rgba",
        "-f", "rawvideo", "-",
    ]
    raw = subprocess.check_output(cmd)
    arr = np.frombuffer(raw, dtype=np.uint8).reshape(target_h, target_w, 4).copy()
    return sk.Image.fromarray(arr, sk.kRGBA_8888_ColorType)


def to_sk_list(arrs):
    return [sk.Image.fromarray(arr, sk.kRGBA_8888_ColorType) for arr in arrs]


def dissolve_concat(seq_a, seq_b, xf=14):
    if not seq_a:
        return list(seq_b)
    if not seq_b:
        return list(seq_a)
    xf = min(xf, len(seq_a), len(seq_b))
    out = list(seq_a[:-xf])
    for k in range(xf):
        alpha_b = (k + 1) / (xf + 1)
        blended = (
            seq_a[-xf + k].astype(np.float32) * (1.0 - alpha_b)
            + seq_b[k].astype(np.float32) * alpha_b
        ).astype(np.uint8)
        out.append(blended)
    out.extend(seq_b[xf:])
    return out


def pad_or_trim(seq, n):
    if len(seq) >= n:
        return seq[:n]
    return seq + [seq[-1]] * (n - len(seq))


def map_global_time_to_media(t):
    """Map global time t -> (phone_spec_or_None, desk_spec_or_None) for contact sheet preview."""
    if t < 6.6:
        return (("android_v2_01_home.mp4", 0.50), None)
    if t < 34.6:
        if t < 10.6:
            return (("android_v2_01_home.mp4", 0.50), None)
        if t < 20.6:
            return (("android_v2_01_home.mp4", 0.50 + (t - 10.6) * 0.95), None)
        if t < 23.2:
            return (("android_v2_01_home.mp4", 10.00), None)
        return (("android_v2_01_home.mp4", min(24.4, 16.20 + (t - 23.2) * 0.80)), None)
    if t < 64.6:
        if t < 37.8:
            return (("android_v2_02_parts_explore.mp4", 0.40), None)
        if t < 48.6:
            return (("android_v2_02_parts_explore.mp4", 0.40 + (t - 37.8) * 0.90), None)
        return (("android_v2_02_parts_explore.mp4", min(27.4, 13.00 + (t - 48.6))), None)
    if t < 89.6:
        if t < 68.4:
            return (("android_v2_03_player.mp4", 0.60), None)
        return (("android_v2_03_player.mp4", min(18.6, 0.60 + (t - 68.4) * 0.90)), None)
    if t < 114.6:
        if t < 101.6:
            return (("android_v2_04_library_stats.mp4", 0.40 + (t - 89.6)), None)
        return (("android_v2_04_library_stats.mp4", min(26.0, 15.40 + (t - 101.6) * 0.90)), None)
    if t < 130.6:
        return (None, None)
    if t < 198.6:
        if t < 139.6:
            return (None, ("__HOME_PNG__", 0.0))
        if t < 150.6:
            return (None, ("desktop_v2_part1.mp4", 11.40 + (t - 139.6)))
        if t < 158.6:
            return (None, ("desktop_v2_all_pages.mp4", 13.00 + (t - 150.6)))
        if t < 166.6:
            return (None, ("desktop_v2_part1.mp4", 25.00 + (t - 158.6)))
        if t < 174.6:
            return (None, ("desktop_v2_all_pages.mp4", 36.50 + (t - 166.6)))
        if t < 184.6:
            return (None, ("desktop_v2_all_pages.mp4", 52.00 + (t - 174.6)))
        return (None, ("desktop_v2_all_pages.mp4", 68.50 + (t - 184.6)))
    if t < 220.6:
        if t < 209.6:
            pt = min(8.8, 0.50 + (t - 198.6) * 0.75)
            dt = min(2.2, 0.35 + (t - 198.6) * 0.16)
            return (("android_v2_05_sync.mp4", pt), ("clip6_sync_desktop.mp4", dt))
        pt = min(14.0, 9.40 + (t - 209.6) * 0.45)
        if t < 214.6:
            dt = 37.50 + (t - 209.6)
            return (("android_v2_05_sync.mp4", pt), ("desktop_v2_all_pages.mp4", dt))
        dt = min(16.5, 9.20 + (t - 214.6))
        return (("android_v2_05_sync.mp4", pt), ("desktop_v2_sync_recent.mp4", dt))
    return (("android_v2_05_sync.mp4", 13.5), ("desktop_v2_sync_recent.mp4", 15.0))


def prepare_segment_media(seg_idx, n_frames):
    """Return (phone_imgs_or_None, desk_imgs_or_None) lists of length n_frames."""
    if seg_idx == 0:
        f0 = decode_clip_range("android_v2_01_home.mp4", 0.50, 0.1, SCR_W, SCR_H)[0]
        return ([sk.Image.fromarray(f0, sk.kRGBA_8888_ColorType)] * n_frames, None)

    if seg_idx == 1:
        # 6.6..10.6 hold (120f), 10.6..20.6 play 0.5..10.0 @0.95x (300f), 20.6..23.2 hold (78f),
        # 23.2..33.4 play 16.2..24.4 @0.8x (306f), 33.4..34.6 hold (36f) -> 840f
        a = decode_clip_range("android_v2_01_home.mp4", 0.50, 9.50, SCR_W, SCR_H, speed=0.95)
        b = decode_clip_range("android_v2_01_home.mp4", 16.20, 8.20, SCR_W, SCR_H, speed=0.80)
        seq_a = [a[0]] * 120 + pad_or_trim(a, 300) + [a[-1]] * 78
        seq_b = pad_or_trim(b, 306) + [b[-1]] * 50
        return (to_sk_list(pad_or_trim(dissolve_concat(seq_a, seq_b, xf=14), n_frames)), None)

    if seg_idx == 2:
        # 34.6..37.8 hold (96f), 37.8..48.6 play 0.4..10.1 @0.9x (324f),
        # 48.6..63.0 play 13.0..27.4 @1.0x (432f), 63.0..64.6 hold (48f) -> 900f
        a = decode_clip_range("android_v2_02_parts_explore.mp4", 0.40, 9.70, SCR_W, SCR_H, speed=0.90)
        b = decode_clip_range("android_v2_02_parts_explore.mp4", 13.00, 14.40, SCR_W, SCR_H, speed=1.00)
        seq_a = [a[0]] * 96 + pad_or_trim(a, 324)
        seq_b = pad_or_trim(b, 432) + [b[-1]] * 62
        return (to_sk_list(pad_or_trim(dissolve_concat(seq_a, seq_b, xf=14), n_frames)), None)

    if seg_idx == 3:
        # 64.6..68.4 hold (114f), 68.4..88.4 play 0.6..18.6 @0.9x (600f), hold (36f) -> 750f
        a = decode_clip_range("android_v2_03_player.mp4", 0.60, 18.00, SCR_W, SCR_H, speed=0.90)
        seq = pad_or_trim([a[0]] * 114 + a, n_frames)
        return (to_sk_list(seq), None)

    if seg_idx == 4:
        # 89.6..101.6 play 0.4..12.4 @1.0x (360f), 101.6..113.4 play 15.4..26.0 @0.9x (354f), hold (36f) -> 750f
        a = decode_clip_range("android_v2_04_library_stats.mp4", 0.40, 12.00, SCR_W, SCR_H, speed=1.00)
        b = decode_clip_range("android_v2_04_library_stats.mp4", 15.40, 10.60, SCR_W, SCR_H, speed=0.90)
        seq_a = pad_or_trim(a, 360)
        seq_b = pad_or_trim(b, 354) + [b[-1]] * 50
        return (to_sk_list(pad_or_trim(dissolve_concat(seq_a, seq_b, xf=14), n_frames)), None)

    if seg_idx == 5:
        # Pure vector efficiency comparison stage (no video frames needed)
        return (None, None)

    if seg_idx == 6:
        # Desktop ALL Pages (130.6..198.6 = 68.0s = 2040f):
        #   6A 首页 (9.0s = 270f): scout_desk/01_home.png
        #   6B 探索 (11.0s = 330f): desktop_v2_part1 11.4..22.4
        #   6C 媒体库 (8.0s = 240f): desktop_v2_all_pages 13.0..21.0
        #   6D 智能歌单 (8.0s = 240f): desktop_v2_part1 25.0..33.0
        #   6E 最近播放 (8.0s = 240f): desktop_v2_all_pages 36.5..44.5
        #   6F 播放统计 (10.0s = 300f): desktop_v2_all_pages 52.0..62.0
        #   6G 全屏双栏播放页 (14.0s = 420f): desktop_v2_all_pages 68.5..82.5
        xf = 12
        c_home = [decode_image_as_arr(SCOUT_DESK / "01_home.png", DESK_W, DESK_H)] * (270 + xf)
        c_exp = pad_or_trim(decode_clip_range("desktop_v2_part1.mp4", 11.40, 11.00, DESK_W, DESK_H), 330 + xf)
        c_lib = pad_or_trim(decode_clip_range("desktop_v2_all_pages.mp4", 13.00, 8.00, DESK_W, DESK_H), 240 + xf)
        c_smt = pad_or_trim(decode_clip_range("desktop_v2_part1.mp4", 25.00, 8.00, DESK_W, DESK_H), 240 + xf)
        c_rec = pad_or_trim(decode_clip_range("desktop_v2_all_pages.mp4", 36.50, 8.00, DESK_W, DESK_H), 240 + xf)
        c_sta = pad_or_trim(decode_clip_range("desktop_v2_all_pages.mp4", 52.00, 10.00, DESK_W, DESK_H), 300 + xf)
        c_ply = pad_or_trim(decode_clip_range("desktop_v2_all_pages.mp4", 68.50, 14.00, DESK_W, DESK_H), 420 + xf)

        seq = c_home
        for nxt in (c_exp, c_lib, c_smt, c_rec, c_sta, c_ply):
            seq = dissolve_concat(seq, nxt, xf=xf)
        return (None, to_sk_list(pad_or_trim(seq, n_frames)))

    if seg_idx == 7:
        # Dual-Device Cloud Sync (198.6..220.6 = 22.0s = 660f):
        #   7A (11.0s = 330f): Phone taps 同步 -> spins live <-> Desktop Mov.云同步账号 已登录
        #   7B (11.0s = 330f): Phone 媒体库 <-> Desktop 最近播放 (5s) -> 科尔托全集 159 首 (6s)
        xf = 14
        pa = pad_or_trim(decode_clip_range("android_v2_05_sync.mp4", 0.50, 8.30, SYNC_PH_W, SYNC_PH_H, speed=0.75), 330 + xf)
        pb = pad_or_trim(decode_clip_range("android_v2_05_sync.mp4", 9.40, 4.60, SYNC_PH_W, SYNC_PH_H, speed=0.45), 330 + xf)
        p_seq = pad_or_trim(dissolve_concat(pa, pb, xf=xf), n_frames)

        da = pad_or_trim(decode_clip_range("clip6_sync_desktop.mp4", 0.35, 1.85, SYNC_DK_W, SYNC_DK_H, speed=0.17), 330 + xf)
        db1 = pad_or_trim(decode_clip_range("desktop_v2_all_pages.mp4", 37.50, 5.00, SYNC_DK_W, SYNC_DK_H), 150 + xf)
        db2 = pad_or_trim(decode_clip_range("desktop_v2_sync_recent.mp4", 9.20, 6.00, SYNC_DK_W, SYNC_DK_H), 180 + xf)
        d_seq = dissolve_concat(da, db1, xf=xf)
        d_seq = dissolve_concat(d_seq, db2, xf=xf)
        d_seq = pad_or_trim(d_seq, n_frames)
        return (to_sk_list(p_seq), to_sk_list(d_seq))

    # seg_idx == 8 (Closing)
    pf = decode_clip_range("android_v2_05_sync.mp4", 13.5, 0.3, SYNC_PH_W, SYNC_PH_H)[0]
    df = decode_clip_range("desktop_v2_sync_recent.mp4", 15.0, 0.3, SYNC_DK_W, SYNC_DK_H)[0]
    return (
        [sk.Image.fromarray(pf, sk.kRGBA_8888_ColorType)] * n_frames,
        [sk.Image.fromarray(df, sk.kRGBA_8888_ColorType)] * n_frames,
    )


def audit_glyphs():
    """Verify every character used in labels exists in Microsoft YaHei / Noto Serif SC."""
    sample_texts = [
        "为古典乐迷打造的跨端播放器把古典音乐放进自己的播放器",
        "首页追更分P与探索三页播放页媒体库与统计轻快省电桌面端全页面跨端云同步",
        "只留关注里的音乐区自动筛掉非音乐分区动态生活游戏音乐区",
        "只看某位UP主一键筛选单人投稿图文与转发动态按音乐相关过滤闲聊转发视频直接听看到好录音点开即播卡片内直听",
        "48小时全集一键展开先看全部分P不打断播放81个分P清晰规整曲名编号一目了然支持内搜冬日之梦多平台聚合搜索491个智能歌单按作曲家演奏者与作品归类一次搜索直达全网按平台分栏呈现不混排",
        "专注古典播放页封面居中曲目信息清晰克制左滑队列按作品分组的队列整套多P顺序归组支持折叠360个分P井然有序一键定位当前乐章右滑评论看原稿与简介不跳出直接乐评",
        "多来源统一媒体库跨来源统一歌单在线收藏与本地录音共存按真实时长统计长篇交响曲不再被短曲淹没按作曲家与作品回顾清晰记录每一段聆听旅程",
        "更轻更省电同曲熄屏连播真机实测对比B站官方冷启动速度快2.5×熄屏连播耗电省电37%退后台常驻内存低7.8×不易杀后台播放中后台总内存205MBvs1,130MB长时熄屏听古典更安心",
        "桌面端首页追更续播与歌单同屏呈现探索中英双语自动扩展检索媒体库本地歌单与多平台收藏合一智能歌单378个专题最近播放精确记忆续播进度随时接上播放统计按真实时长记录每一部作品双栏古典播放页乐章章节原稿简介与队列同屏",
        "同账号自动云同步手机与电脑登录同一Mov.账号无需繁琐配置歌单续播与统计两端一致手机听到一半回到电脑无缝接着听",
        "→←·×",
    ]
    missing = []
    for face in ("cn", "heavy", "title"):
        f = font(face, 24)
        for s in sample_texts:
            glyphs = f.textToGlyphs(s)
            for ch, g in zip(s, glyphs):
                if g == 0 and ch not in " ":
                    missing.append((face, ch))
    if missing:
        raise RuntimeError(f"Missing glyphs detected: {missing[:10]}")
    print("Glyph audit PASSED (0 missing glyphs across cn/heavy/title)", flush=True)


def iter_seg6_frames(n_frames):
    """Stream Desktop Act 06 (68s) one sub-clip at a time (<400MB RAM instead of 5.2GB)."""
    xf = 12
    specs = [
        ("img", SCOUT_DESK / "01_home.png", 0.0, 9.0, 270),
        ("vid", "desktop_v2_part1.mp4", 11.40, 11.00, 330),
        ("vid", "desktop_v2_all_pages.mp4", 13.00, 8.00, 240),
        ("vid", "desktop_v2_part1.mp4", 25.00, 8.00, 240),
        ("vid", "desktop_v2_all_pages.mp4", 36.50, 8.00, 240),
        ("vid", "desktop_v2_all_pages.mp4", 52.00, 10.00, 300),
        ("vid", "desktop_v2_all_pages.mp4", 68.50, 14.00, 420),
    ]
    yielded = 0
    tail = None
    for idx, (kind, src, start_s, dur_s, count) in enumerate(specs):
        is_last = idx == len(specs) - 1
        need = count + (0 if is_last else xf)
        if kind == "img":
            im_arr = decode_image_as_arr(src, DESK_W, DESK_H)
            cur = [im_arr] * need
        else:
            cur = pad_or_trim(decode_clip_range(src, start_s, dur_s, DESK_W, DESK_H), need)

        if tail is not None:
            for k in range(xf):
                if yielded >= n_frames:
                    return
                ab = (k + 1) / (xf + 1)
                blended = (
                    tail[k].astype(np.float32) * (1.0 - ab)
                    + cur[k].astype(np.float32) * ab
                ).astype(np.uint8)
                yield sk.Image.fromarray(blended, sk.kRGBA_8888_ColorType)
                yielded += 1
            body = cur[xf:]
        else:
            body = cur

        if not is_last:
            tail = body[-xf:]
            emit = body[:-xf]
        else:
            tail = None
            emit = body

        for arr in emit:
            if yielded >= n_frames:
                return
            yield sk.Image.fromarray(arr, sk.kRGBA_8888_ColorType)
            yielded += 1
            last_arr = arr

    while yielded < n_frames:
        yield sk.Image.fromarray(last_arr, sk.kRGBA_8888_ColorType)
        yielded += 1


def encode_segment(spec):
    seg_idx, t_start, t_end = spec
    f_start = int(round(t_start * FPS))
    f_end = int(round(t_end * FPS))
    n_frames = f_end - f_start

    target = OUT / f"part-{seg_idx:02d}.mp4"
    cmd = [
        "ffmpeg", "-v", "error", "-y",
        "-f", "rawvideo", "-pix_fmt", "rgba", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
        "-colorspace", "bt709", "-color_trc", "bt709", "-color_primaries", "bt709",
        "-c:v", "libx264", "-threads", "2", "-preset", "fast", "-crf", "18", "-g", "60",
        str(target),
    ]
    if seg_idx == 6:
        with subprocess.Popen(cmd, stdin=subprocess.PIPE) as ff:
            for i, d_im in enumerate(iter_seg6_frames(n_frames)):
                t = (f_start + i) / FPS
                arr = render_frame(t, None, d_im)
                ff.stdin.write(arr.tobytes())
    else:
        phone_imgs, desk_imgs = prepare_segment_media(seg_idx, n_frames)
        with subprocess.Popen(cmd, stdin=subprocess.PIPE) as ff:
            for i in range(n_frames):
                t = (f_start + i) / FPS
                p_im = phone_imgs[i] if phone_imgs is not None else None
                d_im = desk_imgs[i] if desk_imgs is not None else None
                arr = render_frame(t, p_im, d_im)
                ff.stdin.write(arr.tobytes())
    if ff.returncode:
        raise RuntimeError(f"FFmpeg failed on segment {seg_idx}")
    print(f"Rendered {target.name} ({n_frames} frames, {t_start:.1f}s-{t_end:.1f}s)", flush=True)


def render_contact(times):
    audit_glyphs()
    cols = 4
    rows = (len(times) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * 480, rows * 270), (16, 14, 12))
    for i, t in enumerate(times):
        p_spec, d_spec = map_global_time_to_media(t)
        p_img = None
        d_img = None
        if p_spec is not None:
            pw, ph = (SYNC_PH_W, SYNC_PH_H) if t >= 198.6 else (SCR_W, SCR_H)
            p_img = decode_single_frame(p_spec, pw, ph)
        if d_spec is not None:
            dw, dh = (SYNC_DK_W, SYNC_DK_H) if t >= 198.6 else (DESK_W, DESK_H)
            d_img = decode_single_frame(d_spec, dw, dh)
        arr = render_frame(t, p_img, d_img)
        im = Image.fromarray(arr).convert("RGB").resize((480, 270), Image.Resampling.LANCZOS)
        sheet.paste(im, ((i % cols) * 480, (i // cols) * 270))
    out_jpg = OUT / "contact.jpg"
    sheet.save(out_jpg, quality=92)
    print(f"Saved contact sheet ({len(times)} frames): {out_jpg}", flush=True)


def render_video(resume=False):
    audit_glyphs()
    if not resume:
        for old in OUT.glob("part-*.mp4"):
            old.unlink()
    todo = [
        s for s in SEGMENTS
        if not (resume and (OUT / f"part-{s[0]:02d}.mp4").exists() and (OUT / f"part-{s[0]:02d}.mp4").stat().st_size > 50_000)
    ]
    if todo:
        with ProcessPoolExecutor(max_workers=min(3, len(todo))) as pool:
            list(pool.map(encode_segment, todo))
    # Hero poster: dual-device Cloud Sync bridge (203.4s)
    p_spec, d_spec = map_global_time_to_media(203.4)
    poster_arr = render_frame(
        203.4,
        decode_single_frame(p_spec, SYNC_PH_W, SYNC_PH_H),
        decode_single_frame(d_spec, SYNC_DK_W, SYNC_DK_H),
    )
    Image.fromarray(poster_arr).convert("RGB").save(OUT / "demo-poster.webp", quality=92)


def mux():
    from score import compose

    compose(
        OUT / "score.wav",
        duration=TOTAL_DUR,
        tap_events=TAP_EVENTS,
        click_events=CLICK_EVENTS,
        swipe_events=SWIPE_EVENTS,
        sync_events=SYNC_EVENTS,
    )
    (OUT / "shots.txt").write_text(
        "".join(f"file 'part-{s[0]:02d}.mp4'\n" for s in SEGMENTS), encoding="utf-8"
    )
    subprocess.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-f", "concat", "-i", "shots.txt",
            "-i", "score.wav",
            "-c:v", "copy",
            "-c:a", "aac", "-b:a", "192k",
            "-shortest", "-movflags", "+faststart",
            "render.mp4",
        ],
        check=True,
        cwd=OUT,
    )
    (OUT / "render.mp4").replace(OUT / "demo.mp4")

    web = OUT / "web"
    web.mkdir(exist_ok=True)
    subprocess.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-i", "demo.mp4",
            "-vf", "scale=1280:720:flags=lanczos",
            "-preset", "medium", "-crf", "22", "-g", "60",
            "-c:v", "libx264", "-c:a", "copy",
            "-movflags", "+faststart",
            "web/demo.mp4",
        ],
        cwd=OUT,
        check=True,
    )
    with Image.open(OUT / "demo-poster.webp") as im:
        im.resize((1280, 720), Image.Resampling.LANCZOS).save(web / "demo-poster.webp", quality=88)

    # Sync to local site assets if present
    site_assets = OUT / "site" / "assets"
    if site_assets.exists():
        shutil.copy2(web / "demo.mp4", site_assets / "demo.mp4")
        shutil.copy2(web / "demo-poster.webp", site_assets / "demo-poster.webp")

    size_master = (OUT / "demo.mp4").stat().st_size / (1024 * 1024)
    size_web = (web / "demo.mp4").stat().st_size / (1024 * 1024)
    print(f"DONE: master={size_master:.2f} MiB, web={size_web:.2f} MiB", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--contact", action="store_true")
    parser.add_argument("--video", action="store_true")
    parser.add_argument("--mux", action="store_true")
    parser.add_argument("--resume", action="store_true")
    args = parser.parse_args()
    if args.contact:
        render_contact(
            [
                2.5,    # 01 Opening with OS icons
                9.5,    # 02 Act 1: Music zone filter
                17.0,   # 03 Act 1: UP picker
                21.5,   # 04 Act 1: Single UP filtered result
                28.5,   # 05 Act 1: Reposts direct play
                36.8,   # 06 Act 2: 48h Tchaikovsky
                44.5,   # 07 Act 2: 81-part sheet + clean morph
                52.5,   # 08 Act 2: Multi-platform Explore (pure icons)
                60.5,   # 09 Act 2: Live search + 491 Smart Lists
                68.0,   # 10 Act 3: Classical Now Playing
                78.0,   # 11 Act 3: Grouped 360-part queue
                87.2,   # 12 Act 3: Original title & comments
                94.5,   # 13 Act 4: Unified Library (pure source icons)
                100.0,  # 14 Act 4: Bach unified playlist
                110.5,  # 15 Act 4: Listening Stats (41h 14m + composer)
                122.0,  # 16 Act 5: Efficiency comparison (338ms / 37% / 7.8x)
                135.0,  # 17 Act 6A: Desktop Home + OS icons
                146.0,  # 18 Act 6B: Desktop Explore bilingual expansion
                154.5,  # 19 Act 6C: Desktop Library
                162.5,  # 20 Act 6D: Desktop Smart Lists (378)
                170.5,  # 21 Act 6E: Desktop Recent Plays
                179.5,  # 22 Act 6F: Desktop Playback Stats (a26637b clean UI)
                191.0,  # 23 Act 6G: Desktop Fullscreen Split Player (Busch Quartet + chapters)
                203.5,  # 24 Act 7A: Dual-device Cloud Sync bridge (live tap 同步)
                216.0,  # 25 Act 7B: Dual-device synced playlists (159 Cortot)
                225.5,  # 26 Closing with OS icons + Schnabel BGM credit
            ]
        )
    else:
        if not args.mux or args.video:
            render_video(resume=args.resume)
        if not args.video or args.mux:
            mux()
