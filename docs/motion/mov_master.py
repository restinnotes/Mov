"""Mov. Master Demo Film (228.6s / 3m 49s, 16:9, 30 fps).

Musical canvas:
- Artur Schnabel — Beethoven Piano Sonata No. 30 in E major, Op. 109, I (Vivace, ma non troppo)
- Paired with whisper-subtle spatial UI foley via score.py (taps, clicks, air swipes, cloud sync).

Editorial & visual principles:
- Complete, uncropped Phone and Desktop frames everywhere (zero awkward square crops).
- Clean editorial typography on the left (phone) / top header (desktop) with gentle gold focus boxes.
- Natural real-device pacing (~0.8x-1.05x human speed, zero zombie slow-mo and zero frantic rushing).
- Narrative priority:
  01 跨来源歌单 (unified library, cross-source playlists, multi-platform search, Bili multi-P -> playlist)
  02 古典播放与追更 (3-page classical player + home music-partition updates)
  03 桌面端全页面 (full-screen desktop Home, bilingual Explore, Library, Recent, Dual-pane Player)
  04 跨端云同步 (Phone <-> Cloud <-> Desktop live sync + shared playlists)
  05 轻快 · 省电 (full real-device ADB benchmark vs Bilibili: cold start, battery, memory, threads/CPU)
  06 智能歌单与统计 (auto classical grouping, multi-version comparison, real listening-time stats)

Usage:
  python docs/motion/mov_master.py --proof        # Glyph audit + 24-frame contact sheet
  python docs/motion/mov_master.py                # Full render (1600x900 master + 1280x720 web + cover)
  python docs/motion/mov_master.py --only 0 1 5   # Render specific segment indices
"""

from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass
from pathlib import Path
import argparse
import math
import subprocess as sp
import cv2
import numpy as np
import skia as sk
from PIL import Image, ImageDraw

import film as f
import score

cv2.setNumThreads(1)

REPO = f.REPO
CLIPS = f.CLIPS_DIR
OUT = REPO / "dist" / "mov-master"
WEB = OUT / "web"
CACHE = REPO / ".tmp" / "master-render"
for _d in (OUT, WEB, CACHE):
    _d.mkdir(parents=True, exist_ok=True)

W, H, FPS = 1600, 900, 30
TOTAL_DUR = 228.6
RGB = sk.kRGBA_8888_ColorType

# Complete uncropped device rectangles
# Phone on Right: exact 1280:2772 aspect ratio -> 366 x 792
PH_W, PH_H = 366, 792
PH_X, PH_Y = 1018, 76
PH_R, PH_BEZEL = 32, 10

# Desktop Centered-Large: exact 1346:842 aspect ratio -> 1120 x 700
DK_W, DK_H = 1120, 700
DK_X, DK_Y = 240, 160
DK_R = 14

# Dual-device geometry (matches film.py's sync bridge coordinates)
SYNC_PH_W, SYNC_PH_H = f.SYNC_PH_W, f.SYNC_PH_H
SYNC_PH_X, SYNC_PH_Y = f.SYNC_PH_X, f.SYNC_PH_Y
SYNC_PH_R, SYNC_PH_BEZEL = f.SYNC_PH_R, f.SYNC_PH_BEZEL
SYNC_DK_W, SYNC_DK_H = f.SYNC_DK_W, f.SYNC_DK_H
SYNC_DK_X, SYNC_DK_Y = f.SYNC_DK_X, f.SYNC_DK_Y
SYNC_DK_R = f.SYNC_DK_R

# 6-Act Timeline (Total = 228.6s)
ACT_RANGES = [
    (7.5, 56.5, "01", "跨来源歌单"),
    (56.5, 107.5, "02", "播放与追更"),
    (107.5, 153.5, "03", "桌面端体验"),
    (153.5, 176.5, "04", "跨端云同步"),
    (176.5, 195.5, "05", "实测对比"),
    (195.5, 220.6, "06", "歌单与统计"),
]


@dataclass(frozen=True)
class ClipSpec:
    source: str
    begin: float
    end: float


@dataclass(frozen=True)
class Segment:
    idx: int
    name: str
    t0: float
    t1: float
    mode: str  # opening | phone | desktop | sync | bench | closing
    act_idx: int  # -1 for opening/closing
    clips: tuple  # tuple of ClipSpec (played sequentially or paired for sync)


# Library clip: prefers newly recorded clean cut4_library.mp4 (zero NeriPlayer); falls back cleanly
LIB_CLIP = "cut4_library.mp4" if (CLIPS / "cut4_library.mp4").exists() else "android_v2_04_library_stats.mp4"

SEGMENTS = [
    Segment(0, "opening", 0.0, 7.5, "opening", -1, ()),
    # Act 01: 跨来源歌单 (7.5 -> 56.5, 49s)
    Segment(1, "01a_library", 7.5, 23.5, "phone", 0, (ClipSpec(LIB_CLIP, 0.2, 17.0),)),
    Segment(2, "01b_search", 23.5, 37.5, "phone", 0, (ClipSpec("android_v2_02_parts_explore.mp4", 13.8, 28.8),)),
    Segment(3, "01c_opus", 37.5, 56.5, "phone", 0, (ClipSpec("cut3_opus.mp4", 0.4, 20.8),)),
    # Act 02: 古典播放与追更 (56.5 -> 107.5, 51s)
    Segment(4, "02a_player", 56.5, 84.5, "phone", 1, (ClipSpec("cut3_bach.mp4", 0.3, 28.5),)),
    Segment(5, "02b_home", 84.5, 107.5, "phone", 1, (ClipSpec("android_v2_01_home.mp4", 0.5, 24.2),)),
    # Act 03: 桌面端全页面 (107.5 -> 153.5, 46s)
    Segment(
        6,
        "03a_desk_home_search",
        107.5,
        122.5,
        "desktop",
        2,
        (
            ClipSpec("desktop_v2_part1.mp4", 0.5, 5.2),
            ClipSpec("desktop_v2_part1.mp4", 11.0, 21.8),
        ),
    ),
    Segment(
        7,
        "03b_desk_lib_recent",
        122.5,
        136.5,
        "desktop",
        2,
        (
            ClipSpec("desktop_v2_all_pages.mp4", 22.8, 31.8),
            ClipSpec("desktop_v2_all_pages.mp4", 36.2, 44.8),
        ),
    ),
    Segment(
        8,
        "03c_desk_player",
        136.5,
        153.5,
        "desktop",
        2,
        (ClipSpec("desktop_v2_all_pages.mp4", 67.8, 84.8),),
    ),
    # Act 04: 跨端云同步 (153.5 -> 176.5, 23s)
    Segment(
        9,
        "04a_sync_live",
        153.5,
        166.0,
        "sync",
        3,
        (
            ClipSpec("android_v2_05_sync.mp4", 0.2, 13.5),
            ClipSpec("clip6_sync_desktop_clean.png", 0.0, 0.0),
        ),
    ),
    Segment(
        10,
        "04b_sync_shared",
        166.0,
        176.5,
        "sync",
        3,
        (
            ClipSpec("cut3_fischer.mp4", 0.3, 10.8),
            ClipSpec("cut3_desk.mp4", 0.2, 8.8),
        ),
    ),
    # Act 05: 真机实测对比 B 站官方 (176.5 -> 195.5, 19s)
    Segment(11, "05_benchmark", 176.5, 195.5, "bench", 4, ()),
    # Act 06: 锦上添花 · 智能歌单与实听统计 (195.5 -> 220.6, 25.1s)
    Segment(12, "06a_smart_works", 195.5, 209.0, "phone", 5, (ClipSpec("cut3_works.mp4", 0.3, 13.8),)),
    Segment(13, "06b_stats", 209.0, 220.6, "phone", 5, (ClipSpec("cut3_stats.mp4", 0.2, 8.8),)),
    # Closing (220.6 -> 228.6, 8s)
    Segment(14, "closing", 220.6, 228.6, "closing", -1, ()),
]


# --- Tactile SFX cue map synchronized to exact real UI interactions ---
TAP_EVENTS = [
    # 01a_library (7.5 -> 23.5): tap Bili (9.50), tap Bach playlist (12.64), tap Offline (17.79), tap Classical (20.45)
    (9.50, 0.32),
    (12.64, 0.32),
    (17.79, 0.32),
    (20.45, 0.32),
    # 01b_search (23.5 -> 37.5): tap search chip at source 19.2 -> 23.5 + (19.2-13.8)/15*14 = 28.54
    (28.54, 0.32),
    # 01c_opus (37.5 -> 56.5): tap Tchaik (2.0 -> 39.0), type 13 (7.5 -> 44.1), select (15.0 -> 51.1), export (17.5 -> 53.4)
    (39.00, 0.32),
    (44.10, 0.32),
    (51.10, 0.32),
    (53.40, 0.32),
    # 02a_player (56.5 -> 84.5): long-press heart (24.0 -> 80.0)
    (80.00, 0.32),
    # 02b_home (84.5 -> 107.5): tap filter (4.2 -> 88.1), tap UP (8.0 -> 91.8), tap all (14.0 -> 97.6), tap posts (17.5 -> 101.0)
    (88.10, 0.32),
    (91.80, 0.32),
    (97.60, 0.32),
    (101.00, 0.32),
    # 04a_sync_live (153.5 -> 166.0): tap 同步 (3.0 -> 156.1)
    (156.10, -0.55),
    # 04b_sync_shared (166.0 -> 176.5): open Edwin Fischer (4.2 -> 169.9)
    (169.90, -0.55),
    # 06a_smart_works (195.5 -> 209.0): tap 作品 (6.5 -> 201.7), open Brahms (7.75 -> 203.0)
    (201.70, 0.32),
    (203.00, 0.32),
]

CLICK_EVENTS = [
    # 03a_desk_home_search: click search chip (13.5 in second subclip -> ~114.6)
    (112.50, -0.15),
    (114.60, 0.05),
    # 03b_desk_lib_recent: click Bili source tab (~127.6), switch to recent (~131.0)
    (127.60, -0.10),
    (131.00, -0.25),
    # 03c_desk_player: expand dual-pane player (68.0 -> 136.7), scroll chapters (73.5 -> 142.2)
    (136.70, 0.10),
    (142.20, 0.15),
]

SWIPE_EVENTS = [
    # 02a_player (56.5 -> 84.5):
    # source 3.0 -> 59.18 left (queue); 14.0 -> 70.10 right (center); 16.0 -> 72.08 right (comments); 21.0 -> 77.05 left (center)
    (59.18, "left"),
    (70.10, "right"),
    (72.08, "right"),
    (77.05, "left"),
]

SYNC_EVENTS = [
    156.35,  # Cloud sync bridge shimmer after tapping 立即同步
    170.20,  # Shared playlist shimmer
]


# --- Editorial beats for Phone segments ---
# (t0, t1, eyebrow, line1, line2, sub, spotlight_norm_or_None, visual_tag_or_None)
PHONE_BEATS = [
    # 01a_library (7.5 -> 23.5)
    (
        7.5, 17.4,
        "01 · 跨来源统一歌单",
        "不同平台的录音", "收进同一份歌单",
        "B 站、网易云、YouTube 与本地文件，都在这一个库里",
        (0.03, 0.14, 0.97, 0.20),
        "sources4",
    ),
    (
        17.4, 23.5,
        "01 · 跨来源统一歌单",
        "下载与本地音频", "自动按作品整理",
        "离线曲目与本地无损井然有序，随时打开离线播放",
        (0.03, 0.21, 0.97, 0.80),
        "sources4",
    ),
    # 01b_search (23.5 -> 37.5)
    (
        23.5, 29.2,
        "01 · 跨平台聚合搜索",
        "想找一份录音", "只搜一次就够了",
        "B 站、网易云、YouTube 同屏聚合，不用来回切 App",
        (0.03, 0.08, 0.97, 0.21),
        "sources3",
    ),
    (
        29.2, 37.5,
        "01 · 跨平台聚合搜索",
        "按作品号直达全网", "对比不同演奏版本",
        "搜索结果按平台清晰分开，看中哪一版直接收进歌单",
        (0.02, 0.23, 0.98, 0.85),
        "sources3",
    ),
    # 01c_opus (37.5 -> 56.5)
    (
        37.5, 46.8,
        "01 · B 站合集唱片化",
        "B 站多 P 合集", "展开就是曲目表",
        "48 小时 81 分 P 规范呈现，按曲名或编号瞬间检索",
        (0.03, 0.24, 0.97, 0.88),
        None,
    ),
    (
        46.8, 56.5,
        "01 · B 站合集唱片化",
        "挑出喜欢的乐章", "单独收进自己的歌单",
        "不必收藏整条长视频，单首也能混编进跨平台歌单",
        (0.03, 0.60, 0.97, 0.96),
        None,
    ),
    # 02a_player (56.5 -> 84.5)
    (
        56.5, 60.0,
        "02 · 三页古典播放页",
        "专注纯粹的", "古典唱片播放页",
        "规范呈现作品名、编号与演奏者，回归听音乐本身",
        (0.05, 0.14, 0.95, 0.74),
        None,
    ),
    (
        60.0, 71.0,
        "02 · 三页古典播放页",
        "左滑按作品分组", "乐章按原顺序连播",
        "360 个分 P 井然有序，整部套曲与交响曲不再乱跳",
        (0.03, 0.08, 0.97, 0.88),
        None,
    ),
    (
        71.0, 79.0,
        "02 · 三页古典播放页",
        "右滑看原稿与评论", "蓝色时间戳直跳乐章",
        "投稿简介、官方章节与乐迷评论就在播放页旁边",
        (0.03, 0.08, 0.97, 0.78),
        None,
    ),
    (
        79.0, 84.5,
        "02 · 三页古典播放页",
        "长按红心", "一秒收进歌单",
        "听到心仪的演奏版本，直接归入你的古典唱片架",
        (0.03, 0.52, 0.97, 0.96),
        None,
    ),
    # 02b_home (84.5 -> 107.5)
    (
        84.5, 88.2,
        "02 · 首页音乐区追更",
        "首页只看关注里的", "音乐区新投稿",
        "自动按音乐分区过滤杂项动态，不错过新上传的录音",
        (0.03, 0.12, 0.97, 0.44),
        "filter",
    ),
    (
        88.2, 98.2,
        "02 · 首页音乐区追更",
        "一键单选 UP 主", "直看 TA 的全部录音",
        "快速聚焦某位常听的搬运或演奏 UP 主，点叉秒切回全部",
        (0.03, 0.18, 0.97, 0.56),
        None,
    ),
    (
        98.2, 107.5,
        "02 · 首页音乐区追更",
        "图文与转发动态", "卡片内直接听",
        "看到关注 UP 主转发推荐的宝藏录音，点开即播",
        (0.03, 0.24, 0.97, 0.82),
        "eq",
    ),
    # 06a_smart_works (195.5 -> 209.0)
    (
        195.5, 202.2,
        "06 · 自动归类与智能歌单",
        "听过的录音", "自动归成智能歌单",
        "无需手动整理，按作曲家、演奏者与作品自动成单",
        (0.03, 0.34, 0.97, 0.85),
        None,
    ),
    (
        202.2, 209.0,
        "06 · 自动归类与智能歌单",
        "同一部作品", "不同演奏放在一起",
        "点开即见不同指挥与乐团版本，随时对照聆听",
        (0.03, 0.14, 0.97, 0.84),
        None,
    ),
    # 06b_stats (209.0 -> 220.6)
    (
        209.0, 220.6,
        "06 · 真实聆听统计",
        "按真实聆听时长", "回顾你的古典旅程",
        "按作曲家、演奏者与作品统计实际播放时间，可一键存成歌单",
        (0.03, 0.18, 0.97, 0.84),
        None,
    ),
]

# Desktop top-header beats: (t0, t1, title, sub, spotlight_norm_or_None, show_os_icons)
DESKTOP_BEATS = [
    (
        107.5, 112.4,
        "桌面端 · 首页",
        "关注更新、最近播放与个人歌单同屏呈现",
        (0.15, 0.10, 0.98, 0.88),
        True,
    ),
    (
        112.4, 122.5,
        "桌面端 · 中英双语聚合搜索",
        "搜英文乐团名，自动匹配中文与全平台录音",
        (0.16, 0.13, 0.97, 0.85),
        False,
    ),
    (
        122.5, 129.8,
        "桌面端 · 统一音乐库",
        "本地歌单、B 站收藏、网易云与 YouTube 一栏切换",
        (0.16, 0.12, 0.97, 0.78),
        False,
    ),
    (
        129.8, 136.5,
        "桌面端 · 最近播放",
        "长录音上次停在哪一乐章，回来直接续播",
        (0.16, 0.14, 0.97, 0.82),
        False,
    ),
    (
        136.5, 153.5,
        "桌面端 · 全屏双栏古典播放页",
        "左侧唱片播控，右侧乐章章节直跳与分组队列同屏展开",
        (0.46, 0.34, 0.95, 0.92),
        True,
    ),
]

# Subtle visual swipe indicators on the phone (t_start, dur, dir, label)
PHONE_SWIPES = [
    (58.85, 1.05, "left", "左滑 · 队列"),
    (71.65, 1.05, "right", "右滑 · 评论"),
]

# Subtle tap ripples on phone (at_t, nx, ny)
PHONE_TAPS = [
    (9.50, 0.50, 0.17),   # 媒体库 -> B站
    (12.64, 0.43, 0.55),  # Johann Sebastian Bach 跨来源歌单
    (17.79, 0.82, 0.17),  # 离线
    (20.45, 0.37, 0.23),  # 古典整理
    (28.54, 0.44, 0.29),  # 舒曼op13 chip
    (39.00, 0.42, 0.24),  # 48h Tchaikovsky
    (53.40, 0.78, 0.87),  # 加入歌单
    (80.00, 0.88, 0.56),  # 长按红心
    (88.10, 0.75, 0.11),  # UP filter
    (91.80, 0.36, 0.34),  # 八桥检校
    (101.00, 0.42, 0.14),  # 图文与转发
    (201.70, 0.45, 0.36),  # 作品 tab
]


# --- Drawing helpers ---

def draw_chrome(c, t, act_idx):
    """Minimal top brand mark + active chapter tag + 6-segment progress bar."""
    if act_idx < 0:
        return
    a = f.in_out(t, 7.5, 220.6, 0.55, 0.55)
    if a <= 0.001:
        return

    icon = f.get_icon_img()
    if icon is not None:
        c.drawImageRect(icon, f.R(54, 24, 32, 32), f.SAMPLING, f.paint(f.IVORY, a * 0.95))
    f.label(c, "Mov.", 96, 40, 31, "serif", f.IVORY, a * 0.96, 0.0)
    f.line(c, 180, 26, 180, 54, f.GOLD, a * 0.38, 1.6)

    t0, t1, num_s, name_s = ACT_RANGES[act_idx]
    act_a = f.in_out(t, t0, t1, 0.42, 0.35)
    f.label(c, num_s, 198, 40, 18, "cap", f.GOLD, a * act_a, 0.0)
    f.label(c, name_s, 230, 40, 21, "heavy", f.IVORY, a * act_a * 0.95, 0.0)

    seg_w, gap = 36, 8
    n_acts = len(ACT_RANGES)
    start_x = W - 54 - (n_acts * seg_w + (n_acts - 1) * gap)
    by = 38
    for s0, s1, _, _ in ACT_RANGES:
        bx = start_x
        f.box(c, bx, by, seg_w, 5, 2.5, f.IVORY, a * 0.18)
        if t >= s1:
            f.box(c, bx, by, seg_w, 5, 2.5, f.GOLD, a * 0.72)
        elif t >= s0:
            prog = f.clamp((t - s0) / (s1 - s0))
            f.box(c, bx, by, max(5.0, seg_w * prog), 5, 2.5, f.GOLD, a * 0.98)
        start_x += seg_w + gap


def draw_swipe_in(c, t, start, dur, direction, text_hint, rx, ry, rw, rh, color=f.GOLD):
    u = (t - start) / dur
    if u <= 0.0 or u >= 1.0:
        return
    env = math.sin(u * math.pi) ** 0.7
    prog = f.smooth(t, start, dur * 0.85)
    y = ry + rh * 0.50
    if direction == "left":
        x0, x1 = rx + rw * 0.82, rx + rw * 0.20
    else:
        x0, x1 = rx + rw * 0.18, rx + rw * 0.80
    xc = x0 + (x1 - x0) * prog

    f.line(c, x0, y, xc, y, color, 0.55 * env, 4.5)
    f.circle(c, xc, y, 22.0, color, 0.34 * env)
    f.circle(c, xc, y, 10.0, f.IVORY, 0.95 * env)

    pw = 166
    px = rx + (rw - pw) / 2.0
    py = y - 66
    f.box(c, px - 2, py + 4, pw + 4, 42, 21, 0xFF000000, 0.45 * env)
    f.box(c, px, py, pw, 40, 20, f.CARD_BG_DARK, 0.94 * env)
    f.box(c, px, py, pw, 40, 20, color, 0.85 * env, 1.6)
    f.label(c, text_hint, px + pw / 2.0, py + 20, 18, "heavy", color, env, 0.5)


def draw_opening(c, t):
    exit_p = f.smooth(t, 6.2, 1.25)
    a = f.out4(t, 0.2, 0.95) * (1.0 - exit_p)
    if a <= 0.001:
        return
    y_shift = -36.0 * exit_p
    f.draw_centered_lockup(c, 310 + y_shift, a)
    f.label(
        c,
        "把散落各处的古典录音，放进同一个播放器",
        800,
        432 + y_shift,
        36,
        "title",
        f.GOLD,
        f.out4(t, 0.65, 0.90) * (1.0 - exit_p),
        0.5,
    )
    f.label(
        c,
        "B 站 · 网易云 · YouTube · 本地音频  ·  跨端同步",
        800,
        494 + y_shift,
        21,
        "cn",
        f.SOFT,
        f.out4(t, 1.15, 0.85) * (1.0 - exit_p) * 0.90,
        0.5,
    )
    f.draw_icon_row(
        c,
        ("android", "windows", "macos", "linux"),
        800,
        592 + y_shift,
        sz=28,
        gap=26,
        lt=max(0.0, t - 1.55),
        a=1.0 - exit_p,
        plate=True,
    )


def draw_closing(c, t):
    lt = t - 220.6
    a = f.out4(lt, 0.15, 1.05) * (1.0 - f.smooth(t, 226.4, 2.2))
    if a <= 0.001:
        return
    f.draw_centered_lockup(c, 270, a)
    f.label(
        c,
        "把散落各处的古典录音，放进同一个播放器",
        800,
        396,
        38,
        "title",
        f.GOLD,
        f.out4(lt, 0.45, 0.85) * a,
        0.5,
    )
    f.draw_icon_row(
        c,
        ("android", "windows", "macos", "linux"),
        800,
        502,
        sz=28,
        gap=24,
        lt=max(0.0, lt - 0.70),
        a=a,
        plate=True,
    )
    f.box(c, 610, 588, 380, 54, 27, f.CARD_BG, a * 0.92)
    f.box(c, 610, 588, 380, 54, 27, f.GOLD, a * 0.46, 1.4)
    f.label(c, "mov-download.pages.dev", 800, 615, 28, "cap", f.IVORY, f.out4(lt, 1.05, 0.8) * a, 0.5)
    f.label(
        c,
        "无广告  ·  低功耗熄屏长听  ·  开源免费",
        800,
        686,
        19,
        "cn",
        f.SOFT,
        f.out4(lt, 1.35, 0.8) * a * 0.88,
        0.5,
    )
    f.label(
        c,
        "Artur Schnabel   ·   Beethoven, Piano Sonata No. 30 in E major, Op. 109 / I",
        800,
        824,
        17,
        "serif",
        f.MUTED,
        f.out4(lt, 1.6, 0.8) * a * 0.82,
        0.5,
    )


def draw_phone_editorial(c, t, phone_img):
    # Complete uncropped phone on the right
    f.draw_phone_at(c, phone_img, PH_X, PH_Y, PH_W, PH_H, PH_R, PH_BEZEL, alpha=1.0)

    # Editorial left block + subtle gold spotlight on phone
    for b0, b1, eyebrow, l1, l2, sub, spot, vis in PHONE_BEATS:
        if not (b0 <= t < b1):
            continue
        a = f.in_out(t, b0, b1, 0.55, 0.45)
        if a <= 0.001:
            break
        lt = t - b0
        rise = 18.0 * (1.0 - f.out4(lt, 0.0, 0.65))
        x0 = 114
        y_base = 316 + rise

        # Gold vertical accent + eyebrow
        f.box(c, x0, y_base - 11, 5, 22, 2.5, f.GOLD, a * 0.92)
        f.label(c, eyebrow, x0 + 18, y_base, 20, "heavy", f.GOLD, a * 0.94, 0.0)

        # Headline (1 or 2 crisp lines)
        f.label(c, l1, x0, y_base + 76, 56, "title", f.IVORY, a, 0.0)
        if l2:
            f.label(c, l2, x0, y_base + 150, 56, "title", f.IVORY, f.out4(lt, 0.12, 0.65) * a, 0.0)
            sub_y = y_base + 224
        else:
            sub_y = y_base + 154

        # Subtitle
        f.label(c, sub, x0, sub_y, 23, "cn", f.SOFT, f.out4(lt, 0.24, 0.65) * a * 0.92, 0.0)

        # Optional clean icon/micro-visual row below subtitle
        vis_y = sub_y + 44
        va = f.out4(lt, 0.35, 0.65) * a
        if vis == "sources4":
            f.vis_source_icons_4(c, x0, vis_y, 320, lt, va)
        elif vis == "sources3":
            f.vis_source_icons(c, x0, vis_y, 280, lt, va)
        elif vis == "filter":
            f.vis_music_filter(c, x0, vis_y, 320, lt, va)
        elif vis == "eq":
            f.vis_equalizer(c, x0, vis_y, 240, lt, va)

        # Gentle gold focus rectangle inside full phone screen
        if spot is not None:
            sa = f.in_out(t, b0 + 0.55, b1 - 0.45, 0.55, 0.45)
            f.draw_spotlight_in(c, PH_X, PH_Y, PH_W, PH_H, *spot, sa * 0.85, f.GOLD, radius=14)
        break

    # Subtle tap ripples & swipe hints on real interactions
    for at, nx, ny in PHONE_TAPS:
        f.draw_tap_in(c, t, at, PH_X, PH_Y, PH_W, PH_H, nx, ny, f.GOLD)
    for st, dur, direction, txt in PHONE_SWIPES:
        draw_swipe_in(c, t, st, dur, direction, txt, PH_X, PH_Y, PH_W, PH_H, f.GOLD)


def draw_desktop_editorial(c, t, desk_img):
    # Complete uncropped huge desktop window centered below header
    f.draw_desktop_at(c, desk_img, DK_X, DK_Y, DK_W, DK_H, DK_R, alpha=1.0)

    for b0, b1, title_s, sub_s, spot, show_os in DESKTOP_BEATS:
        if not (b0 <= t < b1):
            continue
        a = f.in_out(t, b0, b1, 0.50, 0.45)
        if a <= 0.001:
            break
        lt = t - b0
        rise = 10.0 * (1.0 - f.out4(lt, 0.0, 0.55))

        f.label(c, title_s, DK_X, 92 + rise, 36, "title", f.IVORY, a, 0.0)
        f.label(c, sub_s, DK_X, 130 + rise, 20, "cn", f.SOFT, f.out4(lt, 0.12, 0.55) * a * 0.92, 0.0)
        if show_os:
            f.draw_icon_row(
                c,
                ("windows", "macos", "linux"),
                DK_X + DK_W - 86,
                108 + rise,
                sz=22,
                gap=18,
                lt=lt,
                a=a * 0.95,
                plate=True,
            )
        if spot is not None:
            sa = f.in_out(t, b0 + 0.8, b1 - 0.55, 0.55, 0.45)
            f.draw_spotlight_in(c, DK_X, DK_Y, DK_W, DK_H, *spot, sa * 0.78, f.GOLD, radius=12)
        break


def draw_sync_scene(c, t, phone_img, desk_img, seg_name):
    f.draw_phone_at(c, phone_img, SYNC_PH_X, SYNC_PH_Y, SYNC_PH_W, SYNC_PH_H, SYNC_PH_R, SYNC_PH_BEZEL, alpha=1.0)
    f.draw_desktop_at(c, desk_img, SYNC_DK_X, SYNC_DK_Y, SYNC_DK_W, SYNC_DK_H, SYNC_DK_R, alpha=1.0)

    if seg_name == "04a_sync_live":
        f.draw_sync_bridge(c, t, 153.5, 166.0, 156.35)
        f.draw_tap_in(c, t, 156.10, SYNC_PH_X, SYNC_PH_Y, SYNC_PH_W, SYNC_PH_H, 0.78, 0.57, f.GOLD)
        sa = f.in_out(t, 154.2, 165.4, 0.55, 0.45)
        f.draw_spotlight_in(c, SYNC_PH_X, SYNC_PH_Y, SYNC_PH_W, SYNC_PH_H, 0.03, 0.25, 0.97, 0.68, sa * 0.85, f.GOLD)
        f.draw_spotlight_in(c, SYNC_DK_X, SYNC_DK_Y, SYNC_DK_W, SYNC_DK_H, 0.44, 0.36, 0.96, 0.71, sa * 0.85, f.GOLD)
        f.draw_bottom_banner(
            c, t, 153.8, 165.8,
            "登录同一账号，自动跨端云同步",
            "歌单、收藏、最近播放与聆听进度，在手机与电脑之间实时一致",
            accent=f.GOLD,
            icons=("android", "windows", "macos", "linux"),
        )
    else:
        f.draw_sync_bridge(c, t, 166.0, 176.5, 170.20)
        sa = f.in_out(t, 167.2, 175.8, 0.55, 0.45)
        f.draw_spotlight_in(c, SYNC_PH_X, SYNC_PH_Y, SYNC_PH_W, SYNC_PH_H, 0.03, 0.12, 0.97, 0.32, sa * 0.82, f.GOLD)
        f.draw_spotlight_in(c, SYNC_DK_X, SYNC_DK_Y, SYNC_DK_W, SYNC_DK_H, 0.15, 0.12, 0.72, 0.38, sa * 0.82, f.GOLD)
        f.draw_bottom_banner(
            c, t, 166.2, 176.3,
            "手机和电脑，共用同一份歌单",
            "书桌前大屏听完上一乐章，出门拿起手机无缝接着听",
            accent=f.GOLD,
            icons=("android", "windows", "macos", "linux"),
        )


def draw_benchmark_board(c, t):
    """Act 05 (176.5 -> 195.5, 19s): Full real-device ADB benchmark vs Bilibili Official."""
    t0, t1 = 176.5, 195.5
    a = f.in_out(t, t0, t1, 0.65, 0.60)
    if a <= 0.001:
        return
    lt = t - t0
    rise = 20.0 * (1.0 - f.out4(lt, 0.0, 0.75))

    # Serene centered header
    f.label(c, "更轻，更快，更省电", 800, 126 + rise, 50, "title", f.IVORY, a, 0.5)
    f.label(
        c,
        "小米真机同曲同环境 ADB 实测 · 对比 B 站官方",
        800,
        178 + rise,
        20,
        "cn",
        f.SOFT,
        a * 0.90,
        0.5,
    )

    # Main 4-metric comparison panel
    px, py, pw, ph = 170, 214 + rise, 1260, 566
    f.box(c, px - 4, py + 10, pw + 8, ph + 8, 26, 0xFF000000, a * 0.32)
    f.box(c, px, py, pw, ph, 24, f.CARD_BG, a * 0.95)
    f.box(c, px, py, pw, ph, 24, f.GOLD, a * 0.32, 1.5)

    metrics = [
        (
            "冷启动速度（3 轮均值）", "快 2.5×",
            "Mov.", 338.0 / 848.0, "338 ms",
            "B 站官方", 1.0, "848 ms",
        ),
        (
            "熄屏连播耗电（同曲实测）", "省电 37%",
            "Mov.", 78.9 / 124.5, "78.9 mAh/h",
            "B 站 · 听视频", 1.0, "124.5 mAh/h",
        ),
        (
            "退后台常驻内存（防杀后台）", "低 7.8×",
            "Mov.", 104.0 / 814.0, "104 MB",
            "B 站官方", 1.0, "814 MB",
        ),
        (
            "播放中后台总内存（全部进程）", "低 5.5×",
            "Mov.", 205.0 / 1130.0, "205 MB",
            "B 站 · 听视频", 1.0, "1,130 MB",
        ),
    ]

    bar_x = px + 216
    bar_max_w = 796
    row_step = 136

    for idx, (title_m, badge_s, l1, f1, v1, l2, f2, v2) in enumerate(metrics):
        row_y = py + 38 + idx * row_step
        ra = f.out4(lt, 0.40 + idx * 0.55, 0.65) * a
        grow = f.out4(lt, 0.65 + idx * 0.55, 1.15)
        if ra <= 0.001:
            continue

        # Row title + gold badge pill
        f.label(c, title_m, px + 40, row_y, 22, "heavy", f.IVORY, ra, 0.0)
        bf = f.font("heavy", 15)
        bw_pill = bf.measureText(badge_s) + 30
        bx_pill = px + pw - 40 - bw_pill
        f.box(c, bx_pill, row_y - 16, bw_pill, 32, 16, f.GOLD, ra * 0.18)
        f.box(c, bx_pill, row_y - 16, bw_pill, 32, 16, f.GOLD, ra * 0.80, 1.3)
        f.label(c, badge_s, bx_pill + bw_pill / 2.0, row_y, 15, "heavy", f.GOLD, ra, 0.5)

        # Bar 1: Mov. (Gold)
        b1y = row_y + 28
        f.label(c, l1, px + 40, b1y + 10, 17, "heavy", f.GOLD, ra, 0.0)
        f.box(c, bar_x, b1y, bar_max_w, 20, 10, f.IVORY, ra * 0.06)
        w1 = max(20.0, bar_max_w * f1 * grow)
        f.box(c, bar_x, b1y, w1, 20, 10, f.GOLD, ra * 0.96)
        f.label(c, v1, bar_x + bar_max_w + 22, b1y + 10, 18, "cap", f.GOLD, ra, 0.0)

        # Bar 2: Bilibili official (Muted neutral)
        b2y = row_y + 60
        f.label(c, l2, px + 40, b2y + 10, 16, "cn", f.MUTED, ra * 0.92, 0.0)
        f.box(c, bar_x, b2y, bar_max_w, 20, 10, f.IVORY, ra * 0.06)
        w2 = max(20.0, bar_max_w * f2 * grow)
        f.box(c, bar_x, b2y, w2, 20, 10, f.MUTED, ra * 0.42)
        f.label(c, v2, bar_x + bar_max_w + 22, b2y + 10, 17, "cap", f.SOFT, ra * 0.85, 0.0)

        if idx < 3:
            f.line(c, px + 40, row_y + 102, px + pw - 40, row_y + 102, f.IVORY, ra * 0.08, 1.0)

    # Bottom secondary実測 summary strip (threads + idle CPU)
    ba = f.out4(lt, 2.8, 0.8) * a
    f.box(c, 260, 800, 1080, 44, 22, f.CARD_BG_DARK, ba * 0.90)
    f.box(c, 260, 800, 1080, 44, 22, f.GOLD, ba * 0.28, 1.2)
    f.label(
        c,
        "后台常驻线程  75 vs 455（少 6.1×）   ·   退后台静置 20s CPU  0.08 s vs 0.43 s（低 5.4×）",
        800,
        822,
        18,
        "heavy",
        f.GOLD,
        ba * 0.95,
        0.5,
    )
    f.label(
        c,
        "同设备飞行模式 + Wi-Fi 同条件 A/B 实测 · 实际表现随机型与网络环境而异",
        800,
        866,
        15,
        "cn",
        f.MUTED,
        ba * 0.78,
        0.5,
    )


# --- Frame decoding helpers (memory-efficient streaming) ---

def clip_path(name: str) -> Path:
    p = CLIPS / name
    if p.exists():
        return p
    p2 = f.SCOUT_DESK / name
    if p2.exists():
        return p2
    raise FileNotFoundError(name)


def load_still_rgba(name: str, w: int, h: int) -> sk.Image:
    im = Image.open(clip_path(name)).convert("RGBA").resize((w, h), Image.Resampling.LANCZOS)
    return sk.Image.fromarray(np.asarray(im, dtype=np.uint8), RGB)


def decode_still_at(spec: ClipSpec, pos_s: float, w: int, h: int) -> sk.Image:
    if spec.end <= spec.begin:
        return load_still_rgba(spec.source, w, h)
    p = clip_path(spec.source)
    cmd = [
        "ffmpeg", "-v", "error",
        "-ss", f"{pos_s:.4f}",
        "-i", str(p),
        "-vf", f"scale={w}:{h}:flags=lanczos,format=rgba",
        "-frames:v", "1",
        "-f", "rawvideo", "-",
    ]
    raw = sp.check_output(cmd)
    if len(raw) < w * h * 4:
        # Fallback for VFR ADB clips near EOF
        cmd2 = [
            "ffmpeg", "-v", "error",
            "-i", str(p),
            "-vf", f"fps=30,tpad=stop_mode=clone:stop_duration=4,trim=start={pos_s:.4f},scale={w}:{h}:flags=lanczos,format=rgba",
            "-frames:v", "1",
            "-f", "rawvideo", "-",
        ]
        raw = sp.check_output(cmd2)
    arr = np.frombuffer(raw[: w * h * 4], dtype=np.uint8).reshape(h, w, 4).copy()
    return sk.Image.fromarray(arr, RGB)


def stream_clip_frames(spec: ClipSpec, n_frames: int, w: int, h: int):
    if spec.end <= spec.begin:
        img = load_still_rgba(spec.source, w, h)
        for _ in range(n_frames):
            yield img
        return
    p = clip_path(spec.source)
    span = max(0.1, spec.end - spec.begin)
    rate = n_frames / span
    cmd = [
        "ffmpeg", "-v", "error",
        "-threads", "2",
        "-i", str(p),
        "-filter_threads", "2",
        "-vf", f"tpad=stop_mode=clone:stop_duration=4,trim=start={spec.begin:.4f}:end={spec.end:.4f},setpts=PTS-STARTPTS,fps={rate:.7f},scale={w}:{h}:flags=lanczos,format=rgba",
        "-frames:v", str(n_frames),
        "-f", "rawvideo", "-",
    ]
    proc = sp.Popen(cmd, stdout=sp.PIPE)
    fb = w * h * 4
    last_img = None
    yielded = 0
    try:
        while yielded < n_frames:
            chunk = proc.stdout.read(fb)
            if len(chunk) < fb:
                break
            arr = np.frombuffer(chunk, dtype=np.uint8).reshape(h, w, 4).copy()
            last_img = sk.Image.fromarray(arr, RGB)
            yield last_img
            yielded += 1
    finally:
        proc.stdout.close()
        proc.wait()
    while yielded < n_frames:
        yield last_img
        yielded += 1


def stream_segment_media(seg: Segment, n_frames: int):
    if seg.mode in ("opening", "bench", "closing"):
        for _ in range(n_frames):
            yield (None, None)
        return
    if seg.mode == "phone":
        for img in stream_clip_frames(seg.clips[0], n_frames, PH_W * 2, PH_H * 2):
            yield (img, None)
        return
    if seg.mode == "desktop":
        if len(seg.clips) == 1:
            for img in stream_clip_frames(seg.clips[0], n_frames, DK_W, DK_H):
                yield (None, img)
        else:
            spans = [max(0.1, cl.end - cl.begin) for cl in seg.clips]
            total_span = sum(spans)
            counts = [round(n_frames * s / total_span) for s in spans]
            counts[-1] = n_frames - sum(counts[:-1])
            for cl, cnt in zip(seg.clips, counts):
                for img in stream_clip_frames(cl, cnt, DK_W, DK_H):
                    yield (None, img)
        return
    if seg.mode == "sync":
        ph_gen = stream_clip_frames(seg.clips[0], n_frames, SYNC_PH_W * 2, SYNC_PH_H * 2)
        dk_gen = stream_clip_frames(seg.clips[1], n_frames, SYNC_DK_W, SYNC_DK_H)
        for ph, dk in zip(ph_gen, dk_gen):
            yield (ph, dk)


def sample_segment_media(seg: Segment, frac: float):
    frac = f.clamp(frac)
    if seg.mode in ("opening", "bench", "closing"):
        return (None, None)
    if seg.mode == "phone":
        cl = seg.clips[0]
        return (decode_still_at(cl, cl.begin + (cl.end - cl.begin) * frac, PH_W * 2, PH_H * 2), None)
    if seg.mode == "desktop":
        if len(seg.clips) == 1:
            cl = seg.clips[0]
            return (None, decode_still_at(cl, cl.begin + (cl.end - cl.begin) * frac, DK_W, DK_H))
        spans = [max(0.1, cl.end - cl.begin) for cl in seg.clips]
        tot = sum(spans)
        pos = frac * tot
        acc = 0.0
        for cl, spn in zip(seg.clips, spans):
            if pos <= acc + spn or cl is seg.clips[-1]:
                local_f = f.clamp((pos - acc) / spn)
                return (None, decode_still_at(cl, cl.begin + spn * local_f, DK_W, DK_H))
            acc += spn
    if seg.mode == "sync":
        c0, c1 = seg.clips[0], seg.clips[1]
        ph = decode_still_at(c0, c0.begin + (c0.end - c0.begin) * frac, SYNC_PH_W * 2, SYNC_PH_H * 2)
        dk = decode_still_at(c1, c1.begin + (c1.end - c1.begin) * frac, SYNC_DK_W, SYNC_DK_H)
        return (ph, dk)
    return (None, None)


def render_frame_rgba(seg: Segment, t: float, phone_img=None, desk_img=None) -> np.ndarray:
    buf = np.zeros((H, W, 4), dtype=np.uint8)
    surf = sk.Surface.MakeRasterDirect(sk.ImageInfo.Make(W, H, RGB, sk.kPremul_AlphaType), buf)
    c = surf.getCanvas()
    f.draw_stage(c, t)
    if seg.mode == "opening":
        draw_opening(c, t)
    elif seg.mode == "phone":
        draw_phone_editorial(c, t, phone_img)
    elif seg.mode == "desktop":
        draw_desktop_editorial(c, t, desk_img)
    elif seg.mode == "sync":
        draw_sync_scene(c, t, phone_img, desk_img, seg.name)
    elif seg.mode == "bench":
        draw_benchmark_board(c, t)
    elif seg.mode == "closing":
        draw_closing(c, t)
    draw_chrome(c, t, seg.act_idx)
    return buf


# --- Glyph audit & Proof contact sheet ---

def audit_glyphs():
    corpus = [
        "Mov.把散落各处的古典录音，放进同一个播放器mov-download.pages.dev",
        "无广告低功耗熄屏长听开源免费",
        "更轻，更快，更省电小米真机同曲同环境ADB实测对比B站官方",
        "冷启动速度3轮均值快2.5×338ms848ms熄屏连播耗电省电37%78.9mAh/h124.5",
        "退后台常驻内存防杀后台低7.8×104MB814播放中总全部进程5.5×2051,130",
        "后台常驻线程75vs455少6.1×静置20sCPU0.080.435.4×同设备飞行模式Wi-Fi条件A/B实际表现随机型与网络环境而异",
        "登录同一账号，自动跨端云同步歌单、收藏、最近播放与聆听进度，在手机与电脑之间实时一致",
        "手机和电脑，共用同一份歌单书桌前大屏听完上一乐章，出门拿起手机无缝接着听",
    ]
    for _, _, num, name in ACT_RANGES:
        corpus.append(num + name)
    for _, _, eb, l1, l2, sub, _, _ in PHONE_BEATS:
        corpus.extend([eb, l1, l2, sub])
    for _, _, t_s, s_s, _, _ in DESKTOP_BEATS:
        corpus.extend([t_s, s_s])
    text = "".join(set("".join(corpus)))
    missing = []
    for face_key in ("title", "heavy", "cn"):
        ft = f.font(face_key, 28)
        for ch in text:
            if ch.isspace():
                continue
            if ft.textToGlyphs(ch)[0] == 0:
                missing.append((face_key, ch))
    if missing:
        raise RuntimeError(f"Missing glyphs: {missing[:12]}")
    print(f"Glyph audit PASSED ({len(text)} unique chars across title/heavy/cn).")


def build_proof():
    audit_glyphs()
    # Pick 24 representative timestamps covering EVERY act and EVERY beat
    samples = [
        3.5,    # Opening
        14.5,   # 01a Cross-source playlist (Bach 360)
        21.5,   # 01a Offline clean (zero NeriPlayer) + classical organizer
        26.0,   # 01b Explore search entry
        33.5,   # 01b Search results
        41.5,   # 01c Opus 81 parts
        52.5,   # 01c Multi-select export to playlist
        58.2,   # 02a Player center
        65.5,   # 02a Swipe left -> grouped queue
        75.0,   # 02a Swipe right -> source & comments
        82.2,   # 02a Long-press heart -> add to playlist
        88.5,   # 02b Home music-partition updates
        95.2,   # 02b Single UP filter
        103.5,  # 02b Posts & reposts playable
        110.0,  # 03a Desktop home
        118.0,  # 03a Desktop bilingual search
        126.5,  # 03b Desktop library
        133.5,  # 03b Desktop recent
        144.5,  # 03c Desktop fullscreen dual-pane player
        160.0,  # 04a Cloud sync live bridge
        171.5,  # 04b Phone + Desktop shared Edwin Fischer playlist
        186.5,  # 05 Real-device ADB benchmark vs Bilibili
        205.0,  # 06a Smart playlists & same-work versions
        215.0,  # 06b Real listening-time stats
    ]
    cols, rows = 4, 6
    tw, th = 480, 270
    sheet = Image.new("RGB", (cols * tw, rows * (th + 22)), (14, 12, 10))
    draw = ImageDraw.Draw(sheet)
    for j, ts in enumerate(samples):
        seg = next(s for s in SEGMENTS if s.t0 <= ts < s.t1)
        frac = (ts - seg.t0) / (seg.t1 - seg.t0)
        ph, dk = sample_segment_media(seg, frac)
        rgba = render_frame_rgba(seg, ts, ph, dk)
        im = Image.fromarray(rgba).convert("RGB")
        im.save(CACHE / f"proof_{j:02d}.jpg", quality=92)
        x = (j % cols) * tw
        y = (j // cols) * (th + 22)
        sheet.paste(im.resize((tw, th), Image.Resampling.LANCZOS), (x, y))
        mm, ss = divmod(int(ts), 60)
        draw.text((x + 8, y + th + 3), f"{j + 1:02d}  {mm:02d}:{ss:02d}  {seg.name}", fill=(240, 220, 190))
    dest = OUT / "contact.jpg"
    sheet.save(dest, quality=93)
    print(f"Wrote 24-frame contact sheet: {dest}")


# --- Parallel segment encoding & final mux ---

def seg_path(idx: int) -> Path:
    return CACHE / f"seg_{idx:02d}.mp4"


def encode_segment(idx: int):
    seg = SEGMENTS[idx]
    f_start = round(seg.t0 * FPS)
    f_end = round(seg.t1 * FPS)
    n_frames = f_end - f_start

    # Render previous segment's last frame for smooth 14-frame cross-dissolve
    prev_rgba = None
    if idx > 0:
        pseg = SEGMENTS[idx - 1]
        p_ph, p_dk = sample_segment_media(pseg, 0.995)
        prev_rgba = render_frame_rgba(pseg, pseg.t1 - 1.0 / FPS, p_ph, p_dk)

    cmd = [
        "ffmpeg", "-loglevel", "error", "-y",
        "-f", "rawvideo", "-pix_fmt", "rgba",
        "-s", f"{W}x{H}", "-r", str(FPS),
        "-i", "-",
        "-filter_threads", "2",
        "-vf", "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
        "-colorspace", "bt709", "-color_trc", "bt709", "-color_primaries", "bt709",
        "-c:v", "libx264", "-crf", "16", "-preset", "veryfast",
        "-threads", "3", "-g", "60",
        str(seg_path(idx)),
    ]
    with sp.Popen(cmd, stdin=sp.PIPE) as ff:
        for j, (ph, dk) in enumerate(stream_segment_media(seg, n_frames)):
            t = (f_start + j) / FPS
            frame = render_frame_rgba(seg, t, ph, dk)
            if prev_rgba is not None and j < 14:
                alpha = f.smooth(j, 0, 14)
                cv2.addWeighted(prev_rgba, 1.0 - alpha, frame, alpha, 0, dst=frame)
            ff.stdin.write(memoryview(frame))
    if ff.returncode != 0:
        raise RuntimeError(f"ffmpeg failed on segment {idx} ({seg.name})")
    print(f"Encoded seg {idx:02d} ({seg.name}): {seg.t0:.1f}s -> {seg.t1:.1f}s ({n_frames} frames)", flush=True)


def mux_all():
    playlist = CACHE / "concat.txt"
    playlist.write_text(
        "".join(f"file '{seg_path(s.idx).name}'\n" for s in SEGMENTS),
        encoding="utf-8",
    )

    # Mix Schnabel Op. 109 Mvt 1 + whisper-subtle tactile UI foley via score.py
    audio_wav = CACHE / "master_audio.wav"
    score.compose(
        audio_wav,
        duration=TOTAL_DUR,
        tap_events=TAP_EVENTS,
        click_events=CLICK_EVENTS,
        swipe_events=SWIPE_EVENTS,
        sync_events=SYNC_EVENTS,
    )

    # Chapter metadata
    meta_lines = [";FFMETADATA1", "title=Mov. · 为古典乐迷打造的跨端播放器"]
    chapters = [(0.0, 7.5, "Mov.")] + [(a, b, f"{num} · {nm}") for a, b, num, nm in ACT_RANGES] + [(220.6, TOTAL_DUR, "Mov.")]
    for a, b, label in chapters:
        meta_lines.append("[CHAPTER]")
        meta_lines.append("TIMEBASE=1/1000")
        meta_lines.append(f"START={round(a * 1000)}")
        meta_lines.append(f"END={round(b * 1000)}")
        meta_lines.append(f"title={label}")
    meta_path = CACHE / "chapters.txt"
    meta_path.write_text("\n".join(meta_lines) + "\n", encoding="utf-8")

    master_mp4 = OUT / "Mov-master.mp4"
    sp.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-f", "concat", "-safe", "0", "-i", str(playlist),
            "-i", str(audio_wav),
            "-f", "ffmetadata", "-i", str(meta_path),
            "-map", "0:v", "-map", "1:a",
            "-map_chapters", "2", "-map_metadata", "2",
            "-c:v", "copy",
            "-c:a", "aac", "-b:a", "256k",
            "-shortest", "-movflags", "+faststart",
            str(master_mp4),
        ],
        check=True,
    )
    print(f"Wrote master MP4: {master_mp4}", flush=True)

    # 1280x720 web edition
    web_mp4 = WEB / "Mov-master-web.mp4"
    sp.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-i", str(master_mp4),
            "-vf", "scale=1280:720:flags=lanczos",
            "-c:v", "libx264", "-crf", "20", "-preset", "medium",
            "-colorspace", "bt709", "-color_trc", "bt709", "-color_primaries", "bt709",
            "-c:a", "aac", "-b:a", "192k",
            "-movflags", "+faststart",
            str(web_mp4),
        ],
        check=True,
    )
    print(f"Wrote web MP4: {web_mp4}", flush=True)

    # Clean hero cover frame (dual-device sync / opening)
    sp.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-ss", "172.0", "-i", str(master_mp4),
            "-frames:v", "1",
            str(OUT / "cover.png"),
        ],
        check=True,
    )
    print(f"Wrote cover: {OUT / 'cover.png'}", flush=True)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--proof", action="store_true")
    ap.add_argument("--mux", action="store_true")
    ap.add_argument("--only", nargs="+", type=int)
    ap.add_argument("--jobs", type=int, default=4)
    args = ap.parse_args()

    if args.proof:
        build_proof()
    else:
        audit_glyphs()
        if not args.mux:
            targets = args.only if args.only else [s.idx for s in SEGMENTS]
            with ProcessPoolExecutor(args.jobs) as pool:
                list(pool.map(encode_segment, targets))
        if not args.only:
            mux_all()
