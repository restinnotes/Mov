"""Mov. Overview Promo v4 (Lipatti BWV 825 V. Menuet I & II, 147.60s, 1920x1080 @ 60fps).

Major v4 upgrades:
  - Native 60fps master timeline with 1.0x natural real-time playback (zero frame-stretch judder)
  - Dual-platform side-by-side presentation (Windows + Android together for shared core features)
  - Official vector platform icons (Local / Bilibili / NetEase / QQ / YouTube / +) & GitHub icon
  - Zero "YouTube Music" wording and zero hardcoded "五源 / 五个来源" count
  - Ultra-minimal editorial copy (~65% fewer words: headline + at most 1 short sub-line)
  - Dedicated Community & Roadmap finale card (macOS / Community Stats & Picks / More Sources)
  - Closing card with Mov. website + GitHub Octocat icon & repo URL

Usage:
  python docs/motion/lipatti_tour.py preview   # render 16-scene contact sheet for visual QA
  python docs/motion/lipatti_tour.py           # render 60fps master MP4, cover, and verification sheet
"""
from functools import lru_cache
from pathlib import Path
import subprocess as sp
import sys

import av
import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

REPO = Path(__file__).resolve().parents[2]
TMP = REPO / ".tmp"
V5_AND = TMP / "promo_v5_raw" / "android"
V5_DESK = TMP / "promo_v5_raw" / "desktop"
V4_AND = TMP / "promo_v4_raw" / "android"
V3_DESK = TMP / "promo_v3_raw" / "desktop"
V3_AND = TMP / "promo_v3_raw" / "android"
PREVIEW_OLD = TMP / "demo_videos_preview"
WORK = TMP / "lipatti_promo"
ICONS_DIR = WORK / "icons"
WORK.mkdir(parents=True, exist_ok=True)

OUT = REPO / "dist" / "mov-feature-tour"
OUT.mkdir(parents=True, exist_ok=True)

AUDIO = WORK / "lipatti_l049_m05_norm.wav"
AUDIO_SRC = Path(r"D:\music-video-pipeline\lipatti_complete_works\tracks\PH17011\L049-m05.flac")

cv2.setNumThreads(4)
W, H, FPS = 1920, 1080, 60
FONT_DIR = Path("C:/Windows/Fonts")
CN = "msyh.ttc"
BOLD = "msyhbd.ttc"
ROMAN = "georgia.ttf"
GB = "georgiab.ttf"
SERIF_CN = "STZHONGS.TTF"

# Native Mov. Brand Palette (Warm Charcoal + Warm Ivory Paper + Amber Gold)
ACC_DARK = "#f0ba78"
ACC_LIGHT = "#94541c"
INK_DARK = "#f5efe6"
SOFT_DARK = "#c7bcb0"
INK_LIGHT = "#221c17"
SOFT_LIGHT = "#5e5247"


def build_media_index() -> dict[str, Path]:
    media: dict[str, Path] = {}
    for folder in (V5_AND, V5_DESK, V4_AND, V3_DESK, V3_AND, PREVIEW_OLD, REPO / "website" / "help"):
        if not folder.exists():
            continue
        for ext in ("*.mp4", "*.png", "*.webp"):
            for path in folder.glob(ext):
                media.setdefault(path.name, path)
                media.setdefault(path.stem, path)
    return media


MEDIA = build_media_index()


@lru_cache(64)
def font(name, size):
    return ImageFont.truetype(str(FONT_DIR / name), size)


def ease(k):
    k = min(1.0, max(0.0, k))
    return k * k * (3.0 - 2.0 * k)


def txt(d, x, y, s, f=CN, size=36, c=INK_DARK, anc="lm"):
    d.text((x, y), s, font=font(f, size), fill=c, anchor=anc)


def label(d, x, y, s, f=CN, size=40, c=INK_DARK, anc="lm", limit=1750):
    while size > 14 and font(f, size).getlength(s) > limit:
        size -= 1
    txt(d, x, y, s, f, size, c, anc)


def drawlines(d, x, y, s, size, c, limit=900, step=64, f=CN):
    lines = [ln for ln in s.split("|") if ln]
    if not lines:
        return
    min_sz = size
    for line in lines:
        sz = size
        while sz > 14 and font(f, sz).getlength(line) > limit:
            sz -= 1
        min_sz = min(min_sz, sz)
    for j, line in enumerate(lines):
        txt(d, x, y + j * step, line, f, min_sz, c, "lm")


def center(d, y, s, size=40, col=INK_DARK, f=CN, limit=1750):
    label(d, W // 2, y, s, f, size, col, "mm", limit)


def asarr(im):
    return cv2.cvtColor(np.asarray(im), cv2.COLOR_RGB2BGR)


@lru_cache(48)
def load_icon(name: str, size: int) -> Image.Image:
    p = ICONS_DIR / f"{name}.png"
    im = Image.open(p).convert("RGBA")
    return im.resize((size, size), Image.Resampling.LANCZOS)


def paste_icon(canvas: Image.Image, name: str, cx: int, cy: int, size: int) -> None:
    ic = load_icon(name, size)
    canvas.paste(ic, (cx - size // 2, cy - size // 2), ic)


def draw_icon_strip(canvas: Image.Image, d: ImageDraw.ImageDraw, x_right: int, cy: int, keys: list[str], light: bool, pill_size: int = 54, gap: int = 12, align: str = "right") -> None:
    total_w = len(keys) * pill_size + (len(keys) - 1) * gap
    x0 = (x_right - total_w) if align == "right" else (x_right - total_w // 2 if align == "center" else x_right)
    fill = "#f3ece1" if light else "#28221c"
    outline = "#d8c7b0" if light else "#453a30"
    for idx, key in enumerate(keys):
        bx = x0 + idx * (pill_size + gap)
        by = cy - pill_size // 2
        d.rounded_rectangle((bx, by, bx + pill_size, by + pill_size), radius=14, fill=fill, outline=outline, width=2)
        ic_name = f"{key}_{'light' if light else 'dark'}" if key in ("local", "more") else key
        if ic_name == "more_dark":
            ic_name = "more_gold"
        paste_icon(canvas, ic_name, bx + pill_size // 2, cy, round(pill_size * 0.64))


@lru_cache(24)
def frame_mask(w, h, r):
    mask = np.zeros((h, w), np.uint8)
    cv2.rectangle(mask, (0, r), (w - 1, h - r - 1), 255, -1)
    cv2.rectangle(mask, (r, 0), (w - r - 1, h - 1), 255, -1)
    for xx in (r, w - r - 1):
        for yy in (r, h - r - 1):
            cv2.circle(mask, (xx, yy), r, 255, -1, cv2.LINE_AA)
    return mask


def mount(bg, pic, x, y, w, h, r=16):
    ph, pw = pic.shape[:2]
    if pw != w or ph != h:
        interp = cv2.INTER_AREA if (pw > w or ph > h) else cv2.INTER_CUBIC
        pic = cv2.resize(pic, (w, h), interpolation=interp)
    mask = frame_mask(w, h, r)
    alpha = mask[:, :, None].astype(np.float32) / 255.0
    reg = bg[y : y + h, x : x + w]
    reg[:] = (pic * alpha + reg * (1.0 - alpha)).astype(np.uint8)


@lru_cache(8)
def logo(n, light=False):
    a = Image.open(REPO / "icon" / ("mov-dark.png" if light else "mov-light.png")).convert("RGBA")
    w = a.width
    a = a.crop(tuple(round(w * z) for z in (0.061, 0.064, 0.94, 0.941))).resize((n, n), Image.Resampling.LANCZOS)
    mask = Image.new("L", (n * 4, n * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 4 * n - 1, 4 * n - 1), round(n * 1.04), fill=255)
    a.putalpha(mask.resize((n, n), Image.Resampling.LANCZOS))
    return a


@lru_cache(4)
def sheet(theme):
    """Mov. native editorial canvases (zero teal/blue Codex palette)."""
    y, x = np.ogrid[:H, :W]
    if theme == "paper":
        a, b = (250, 246, 239), (235, 227, 214)
    elif theme == "bronze":
        a, b = (38, 30, 24), (20, 16, 13)
    else:
        a, b = (34, 29, 24), (19, 16, 14)
    z = np.clip(np.sqrt(((x - 620) / 1600) ** 2 + ((y - 360) / 1350) ** 2), 0, 1)
    pix = np.array(a) + (np.array(b) - a) * z[:, :, None]
    pix += np.random.default_rng(126).normal(0, 0.9, (H, W, 1))
    im = Image.fromarray(pix.clip(0, 255).astype("uint8"))
    d = ImageDraw.Draw(im, "RGBA")
    outline = (148, 84, 28, 15) if theme == "paper" else (240, 186, 120, 11)
    for ra in range(445, 1100, 14):
        d.ellipse([1970 - ra, 1200 - ra, 1970 + ra, 1200 + ra], outline=outline, width=1)
    return im


def box(y, h, x=0, w=1280):
    return (x, y, w, h)


AND_1280 = box(132, 2580, 0, 1280)
AND_720 = box(72, 1456, 0, 720)
DESK_FULL = box(0, 900, 0, 1440)


def v(name, a=0.0, b=None, rect=None):
    return (name, a, b, rect)


SCENES = []


def sc(end, kind, tag_text, theme, title, sub, icons, *specs):
    start = SCENES[-1][1] if SCENES else 0.0
    SCENES.append((start, end, kind, tag_text, theme, title, sub, icons, specs))


# ── Act I · Menuet I (0.00s - 61.00s) ──────────────────────────────────────
# First note @ 0.59s | A-repeat @ 18.28s | B section @ 34.71s | Menuet II @ 60.98s

# 01 · Dual-platform Hero + Official Multi-Source Icon Strip (NO hardcoded "5 sources")
sc(7.20, "hero_dual", "", "charcoal",
   "古典乐迷的音乐播放器",
   "跨平台歌单 · 双端同步",
   ["local", "bilibili", "netease", "qq", "youtube", "more"],
   v("desk_hero", 1.20, 8.40, DESK_FULL),
   v("and_hero.png", 0, None, AND_1280))

# 02 · Dual-platform Unified Multi-Source Queue (Windows active fold/unfold + Android FULL multi-work queue!)
sc(16.80, "dual_shared", "统一队列", "paper",
   "不同平台，排进同一队列",
   "多来源混排 · 连续分 P 自动折叠",
   ["local", "bilibili", "netease", "qq", "youtube", "more"],
   v("desk_queue_active", 0.60, 10.20, DESK_FULL),
   v("and_queue_grouped", 0.30, 9.90, AND_1280))

# 03 · Android 60fps: Long-press multi-P picker (pick only the movements you want)
sc(25.40, "phone_focus", "多 P 选集", "paper",
   "一条合集，只收你要的乐章",
   "长按封面展开选集|勾选乐章加入歌单或下载",
   [],
   v("and_multip_select", 0.40, 9.00, AND_1280))

# 04 · Android 60fps: Grouped multi-P playback order
sc(34.70, "phone_focus", "分 P 归组", "charcoal",
   "分 P 折叠成组，按原序连播",
   "连续分 P 自动收折|队列再长也一目了然",
   [],
   v("and_queue_grouped", 0.60, 9.90, AND_1280))

# 05 · Android 60fps: Long recording chapter ticks & blue comment timestamp jump (B @ 34.71s)
sc(44.20, "phone_focus", "乐章直跳", "bronze",
   "长录音，按乐章与时间戳直跳",
   "进度条乐章刻度|点击评论蓝色时间点直达",
   [],
   v("and_chapters_hd", 0.60, 10.10, AND_1280))

# 06 · Unified search, including the switch to grouped results
sc(53.60, "search_focus", "聚合搜索", "charcoal",
   "一次搜索，汇总各平台录音",
   "中英文自动关联 · 可综合排序或按平台分组",
   ["bilibili", "netease", "qq", "youtube"],
   v("desk_unified_search", 1.50, 10.90, box(66, 735, 226, 1208)))

# 07 · Android 60fps: Followed Music-Zone Updates & Classical Picks (lands on Menuet II @ 60.98s)
sc(61.00, "phone_focus", "关注与推荐", "paper",
   "关注只留音乐区，推荐只挑古典",
   "多选关注的 UP 主|随时换一批古典录音",
   [],
   v("and_feed_radar", 0.30, 7.70, AND_1280))

# ── Act II · Menuet II (61.00s - 100.88s) ──────────────────────────────────

# 08 · Dual-platform Smart Playlists (Windows + Android side by side on 692 real tracks!)
sc(70.80, "dual_shared", "智能歌单", "paper",
   "听过的录音，离线自动归类",
   "本机按作曲家 · 演奏者 · 作品整理",
   [],
   v("desk_smart", 1.20, 11.00, box(0, 860, 195, 1245)),
   v("and_smart_overview", 0.30, 10.10, AND_1280))

# 09 · Android 60fps: Brahms Symphony No. 4 Work Detail (7 CN/EN uploaders + P13-P16 movements)
sc(82.40, "phone_focus", "按作品找回", "paper",
   "忘了收藏，按作品也能找回",
   "多版本中英文录音汇在一起|分乐章投稿按原序保留",
   [],
   v("and_work_detail", 0.30, 11.90, AND_1280))

# 10 · Dual-platform Real Listening Duration Stats (319h 39m on Windows + Android side by side!)
sc(92.40, "dual_shared", "实听统计", "charcoal",
   "按实听时长，回顾听过的一切",
   "录音 · 作曲家 · 演奏者 · 作品四维统计",
   [],
   v("desk_stats", 21.80, 31.80, box(0, 860, 195, 1245)),
   v("and_stats_real", 0.30, 10.30, AND_1280))

# 11 · Android 60fps: Sleep Timer ("播放完当前歌曲后停止") (lands on Da Capo @ 100.85s)
sc(100.88, "phone_focus", "睡前定时", "bronze",
   "定时到了，等这首放完再停",
   "播完当前歌曲或列表后停止|不再卡在乐章中途",
   [],
   v("and_timer_hd", 0.20, 8.68, AND_1280))

# ── Act III · Menuet I Da Capo (100.88s - 147.60s) ─────────────────────────

# 12 · Dual-platform Live Handoff ("在此继续" live mouse click on Windows + Android playing!)
sc(111.20, "dual_shared", "跨设备续听", "paper",
   "手机听到一半，电脑点一下接着听",
   "进度自动同步 · 续播回退 3 秒",
   [],
   v("desk_handoff_click", 2.00, 12.32, box(0, 900, 195, 1245)),
   v("and_hero.png", 0, None, AND_1280))

# 13 · Dual-platform E2EE Account & Multi-Platform Sync (Windows + Android 60fps side by side!)
sc(120.80, "dual_shared", "加密同步", "charcoal",
   "哪些账号跟着走，自己选",
   "登录信息在本机加密 · 可用总恢复码恢复",
   ["bilibili", "netease", "qq", "youtube"],
   v("desk_binding", 2.00, 11.60, box(45, 785, 225, 1210)),
   v("and_binding_hd", 0.20, 9.80, AND_1280))

# 14 · Android Power, Cold Start & Memory Benchmark (clean, minimal copy!)
sc(131.60, "perf", "性能实测", "charcoal",
   "熄屏连播，每小时省电约 37%",
   "同台 Android 真机实测对比",
   [])

# 15 · Community Support & Future Roadmap (macOS + Community Stats & Picks + More Sources)
sc(140.20, "roadmap", "未来方向", "bronze",
   "感谢大家的下载与支持",
   "接下来，我们会继续打磨这些方向",
   [])

# 16 · Closing Brand Card + Website + Official GitHub Icon & Link (final Bb chord @ 142.48s)
sc(147.60, "outro", "", "charcoal", "", "", [])


def load_image(path, rect):
    im = Image.open(path).convert("RGB")
    arr = cv2.cvtColor(np.asarray(im), cv2.COLOR_RGB2BGR)
    if rect:
        x, y, w, h = rect
        arr = arr[y : y + h, x : x + w]
    return arr


def spec_dims(spec):
    name, _, _, rect = spec
    if rect:
        return rect[2], rect[3]
    p = MEDIA[name]
    if p.suffix.lower() in (".png", ".webp", ".jpg"):
        with Image.open(p) as im:
            return im.size
    with av.open(str(p)) as co:
        st = co.streams.video[0]
        return st.width, st.height


def source_frames(spec, n, midpoint=False):
    """Sample source video at 1.0x natural real-time speed (no time-stretch stutter!)."""
    name, a, b, rect = spec
    p = MEDIA[name]
    if p.suffix.lower() in (".png", ".webp", ".jpg"):
        im = load_image(p, rect)
        yield from ([im] if midpoint else [im] * n)
        return

    with av.open(str(p)) as co:
        st = co.streams.video[0]
        st.thread_count = 4
        st.thread_type = "AUTO"
        dur = float(st.duration * st.time_base) if st.duration else float(co.duration) / 1e6
        sa = max(0.0, min(float(a), max(0.0, dur - 0.1)))
        sb = (dur - 0.04) if b is None else min(float(b), dur - 0.04)
        sb = max(sa + 0.05, sb)

        if midpoint:
            target = sa + min((sb - sa) * 0.55, 3.0)
            co.seek(int(max(0.0, target - 0.5) / float(st.time_base)), stream=st)
            got = None
            for f in co.decode(st):
                got = f
                if f.time is not None and f.time >= target:
                    break
            arr = got.to_ndarray(format="bgr24")
            if rect:
                x, y, w, h = rect
                arr = arr[y : y + h, x : x + w]
            yield arr
            return

        if sa > 0.4:
            co.seek(int(max(0.0, sa - 0.35) / float(st.time_base)), stream=st)
        gen = co.decode(st)
        f = next(gen)
        while f.time is not None and f.time < sa - 0.02:
            nxt_try = next(gen, None)
            if nxt_try is None:
                break
            f = nxt_try
        nxt = next(gen, None)
        cached = None
        for i in range(n):
            # True 1.0x natural playback speed! Holds smoothly on the final frame if scene lingers.
            t = min(sb, sa + i / FPS)
            while nxt is not None and nxt.time is not None and nxt.time <= t:
                f = nxt
                nxt = next(gen, None)
                cached = None
            if cached is None:
                arr = f.to_ndarray(format="bgr24")
                if rect:
                    x, y, w, h = rect
                    arr = arr[y : y + h, x : x + w]
                cached = arr
            yield cached


def prep(row):
    start, end, kind, tag_text, theme, title, sub, icons, specs = row
    light = theme == "paper"
    im = sheet(theme).copy()
    d = ImageDraw.Draw(im)
    fg = INK_LIGHT if light else INK_DARK
    gold = ACC_LIGHT if light else ACC_DARK
    weak = SOFT_LIGHT if light else SOFT_DARK
    bezel = "#d4bfa2" if light else "#4a3e33"
    loc = []

    def brand(x, y, n):
        a = logo(n, light)
        im.paste(a, (x, y), a)

    def tag(x, y, text_val):
        label(d, x, y, "Mov.", GB, 44, fg)
        d.line((x + 142, y - 16, x + 142, y + 20), gold, 2)
        label(d, x + 174, y + 2, text_val, CN, 30, gold)

    def window(k, x, y, w, h, r=16):
        m, n = spec_dims(specs[k])
        sc_f = min(w / m, h / n)
        a, b = round(m * sc_f), round(n * sc_f)
        wx, wy = int(x + (w - a) // 2), int(y + (h - b) // 2)
        loc.append((wx, wy, a, b, r))
        d.rounded_rectangle((wx - 5, wy - 5, wx + a + 4, wy + b + 4), r + 5, fill=bezel)

    if kind == "hero_dual":
        brand(104, 42, 134)
        label(d, 266, 108, "Mov.", GB, 94, fg)
        d.line((550, 62, 550, 156), gold, 2)
        label(d, 594, 80, title, SERIF_CN, 56, fg, limit=820)
        label(d, 596, 146, sub, CN, 30, gold, limit=820)
        if icons:
            draw_icon_strip(im, d, 1844, 110, icons, light, pill_size=56, gap=12, align="right")
        window(0, 189, 270, 1040, 650, 16)
        window(1, 1325, 186, 406, 818, 26)
        label(d, 709, 1036, "Windows", ROMAN, 28, gold, "mm")
        label(d, 1528, 1036, "Android", ROMAN, 28, gold, "mm")

    elif kind in ("dual_shared", "search_focus"):
        # Compact top bar: left title + tag, right icons or short sub-line; balanced dual stage below!
        if tag_text:
            label(d, 74, 62, "Mov.", GB, 34, gold)
            d.line((182, 48, 182, 76), gold, 2)
            label(d, 206, 63, tag_text, CN, 26, weak)
        label(d, 74, 118, title, BOLD, 48, fg, limit=1120)
        if icons:
            draw_icon_strip(im, d, 1846, 98, icons, light, pill_size=54, gap=12, align="right")
        elif sub:
            label(d, 1846, 118, sub, CN, 30, gold, anc="rm", limit=680)
        if kind == "search_focus":
            window(0, 130, 180, 1660, 792, 16)
        else:
            window(0, 167, 239, 1080, 680, 16)
            window(1, 1343, 172, 406, 814, 26)
        if icons and sub:
            center(d, 1032, sub, 30, weak, CN, limit=1500)
        elif kind != "search_focus":
            label(d, 707, 1032, "Windows", ROMAN, 26, gold, "mm")
            label(d, 1546, 1032, "Android", ROMAN, 26, gold, "mm")

    elif kind == "phone_focus":
        window(0, 118, 56, 760, 968, 26)
        tag(956, 224, tag_text)
        label(d, 952, 412, title, BOLD, 58, fg, limit=860)
        d.line((956, 488, 1044, 488), gold, 4)
        drawlines(d, 956, 584, sub, 38, weak, 840, 66)

    elif kind == "perf":
        tag(125, 96, tag_text)
        label(d, 122, 206, title, BOLD, 58, fg)
        label(d, 126, 286, sub, CN, 32, weak)
        for x, t in [(136, "测试项目"), (741, "Mov."), (1295, "哔哩哔哩")]:
            label(d, x, 408, t, GB if x == 741 else BOLD, 36, gold if x == 741 else fg)
        rows = [
            ("熄屏连播耗电", "78.9 mAh/h", "124.5 mAh/h"),
            ("冷启动耗时", "338 ms", "848 ms"),
            ("后台播放内存", "205 MB", "1,130 MB"),
            ("后台常驻内存", "104 MB", "814 MB"),
        ]
        for j, (s, t, u) in enumerate(rows):
            yy = 498 + j * 116
            d.line((127, yy - 50, 1793, yy - 50), "#463c33", 1)
            label(d, 136, yy + 4, s, CN, 35, fg)
            label(d, 741, yy - 5, t, ROMAN, 38, gold)
            label(d, 1295, yy - 5, u, ROMAN, 38, fg)
        label(d, 129, 988, "对照 B 站「听视频」模式真机实测，结果因设备与版本略有差异。", CN, 26, weak)

    elif kind == "roadmap":
        tag(124, 104, tag_text)
        label(d, 120, 218, title, SERIF_CN, 62, fg)
        label(d, 124, 300, sub, CN, 34, gold)

        cards = [
            ("macos_gold", "macOS 客户端", "Mac 端原生适配", "已在规划与开发路线中"),
            ("community_gold", "社区统计与推荐", "看看大家都在听什么", "基于匿名统计发掘好演录"),
            ("more_gold", "更多音乐来源", "持续拓展平台", "不止现有音源，逐步接入"),
        ]
        card_w, card_h = 524, 468
        gap = 50
        x0 = (W - (3 * card_w + 2 * gap)) // 2
        y0 = 406
        for idx, (ic_name, c_title, c_line1, c_line2) in enumerate(cards):
            cx = x0 + idx * (card_w + gap)
            d.rounded_rectangle((cx, y0, cx + card_w, y0 + card_h), radius=24, fill="#241d17", outline="#4d3e31", width=2)
            # Subtle icon circle
            ic_cx, ic_cy = cx + 82, y0 + 88
            d.rounded_rectangle((ic_cx - 42, ic_cy - 42, ic_cx + 42, ic_cy + 42), radius=20, fill="#31261c", outline="#5c4734", width=1)
            paste_icon(im, ic_name, ic_cx, ic_cy, 54)
            label(d, cx + 44, y0 + 206, c_title, BOLD, 40, fg, limit=436)
            d.line((cx + 44, y0 + 258, cx + 110, y0 + 258), gold, 3)
            label(d, cx + 44, y0 + 322, c_line1, CN, 31, gold, limit=436)
            label(d, cx + 44, y0 + 382, c_line2, CN, 27, weak, limit=436)

    elif kind == "outro":
        brand(616, 178, 232)
        label(d, 898, 286, "Mov.", GB, 152, fg)
        center(d, 502, "免费  ·  无广告  ·  开源", 36, gold, CN)
        center(d, 574, "Android      /      Windows", 38, weak, ROMAN)

        # Website + Official GitHub Icon & Repo Link side by side!
        # Left pill: mov-download.pages.dev  |  Right pill: [GitHub Icon] github.com/restinnotes/Mov
        pill_y = 696
        # Website pill
        d.rounded_rectangle((318, pill_y - 44, 868, pill_y + 44), radius=22, fill="#241e18", outline="#544436", width=2)
        label(d, 593, pill_y, "mov-download.pages.dev", ROMAN, 38, gold, "mm")

        # GitHub pill with crisp Octocat vector icon
        d.rounded_rectangle((908, pill_y - 44, 1602, pill_y + 44), radius=22, fill="#241e18", outline="#544436", width=2)
        paste_icon(im, "github_dark", 968, pill_y, 44)
        label(d, 1012, pill_y, "github.com/restinnotes/Mov", ROMAN, 34, fg, "lm")

        center(d, 956, "J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II — Dinu Lipatti (1950)", 24, weak, CN)

    return asarr(im), loc


def render_scene(row, quick=False):
    start, end, kind, tag_text, theme, title, sub, icons, specs = row
    plate, loc = prep(row)
    n = round(end * FPS) - round(start * FPS)
    if quick:
        pics = [next(source_frames(s, 1, midpoint=True)) for s in specs]
        frame = plate.copy()
        for pic, pos in zip(pics, loc):
            mount(frame, pic, *pos)
        if kind == "perf":
            for j, r in enumerate([78.9 / 124.5, 338 / 848, 205 / 1130, 104 / 814]):
                for x, ratio, col in [(741, r, (120, 186, 240)), (1295, 1.0, (176, 188, 199))]:
                    y = 530 + j * 116
                    cv2.line(frame, (x, y), (x + round(421 * ratio), y), col, 9, cv2.LINE_AA)
        yield frame
        return

    gens = [source_frames(s, n) for s in specs]
    prev = None
    master = plate
    back_charcoal = asarr(sheet("charcoal")) if kind == "perf" else None
    back_bronze = asarr(sheet("bronze")) if kind == "roadmap" else None

    for i in range(n):
        arr = [next(g) for g in gens]
        if prev is None or any(x is not y for x, y in zip(prev, arr)):
            frame = plate.copy()
            for pic, pos in zip(arr, loc):
                mount(frame, pic, *pos)
            prev = arr
            master = frame
        else:
            frame = master

        if kind == "perf":
            frame = master.copy()
            for j, r in enumerate([78.9 / 124.5, 338 / 848, 205 / 1130, 104 / 814]):
                t = ease((i - 20 - j * 78) / 68)
                if i < j * 78 + 56:
                    amt = ease((i - 10 - j * 78) / 36)
                    yy = 450 + j * 116
                    reg = frame[yy : yy + 114, 123:1797]
                    reg[:] = cv2.addWeighted(back_charcoal[yy : yy + 114, 123:1797], 1 - amt, reg, amt, 0)
                for x, ratio, col in [(741, r, (120, 186, 240)), (1295, 1.0, (176, 188, 199))]:
                    y = 530 + j * 116
                    if t > 0:
                        cv2.line(frame, (x, y), (x + round(421 * t * ratio), y), col, 9, cv2.LINE_AA)

        elif kind == "roadmap" and i < 210:
            frame = master.copy()
            card_w, gap = 524, 50
            x0 = (W - (3 * card_w + 2 * gap)) // 2
            for idx in range(3):
                t = ease((i - 18 - idx * 45) / 42)
                if t < 1:
                    cx0 = x0 + idx * (card_w + gap) - 4
                    cx1 = cx0 + card_w + 8
                    reg = frame[400:882, cx0:cx1]
                    reg[:] = cv2.addWeighted(back_bronze[400:882, cx0:cx1], 1 - t, reg, t, 0)

        yield frame


def ensure_audio():
    if AUDIO.exists():
        return
    sp.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-ss", "2.40", "-i", str(AUDIO_SRC),
            "-af", "loudnorm=I=-16:TP=-1.5:LRA=14:linear=true",
            "-ar", "48000", "-ac", "2",
            str(AUDIO),
        ],
        check=True,
    )


def build_gallery():
    global MEDIA
    MEDIA = build_media_index()
    thumbs = []
    for i, row in enumerate(SCENES):
        fr = next(render_scene(row, quick=True))
        if i == 0:
            cv2.imwrite(str(WORK / "cover_v4.jpg"), fr, [cv2.IMWRITE_JPEG_QUALITY, 95])
        thumbs.append(cv2.resize(fr, (384, 216), interpolation=cv2.INTER_AREA))
        print(f"{i:02d}  {row[0]:6.2f}-{row[1]:6.2f}s  {row[2]:11s}  {row[5] or row[3]}", flush=True)
    while len(thumbs) % 4:
        thumbs.append(np.zeros_like(thumbs[0]))
    grid = np.vstack([np.hstack(thumbs[j : j + 4]) for j in range(0, len(thumbs), 4)])
    out_img = WORK / "gallery_v4.jpg"
    cv2.imwrite(str(out_img), grid, [cv2.IMWRITE_JPEG_QUALITY, 92])
    print("saved ->", out_img)


def encode_and_pack():
    global MEDIA
    MEDIA = build_media_index()
    ensure_audio()
    total_target = round(SCENES[-1][1] * FPS)
    dur_s = f"{total_target / FPS:.2f}"
    raw_mp4 = WORK / "lipatti_v4_picture.mp4"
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
    prev = None
    last = None
    last_data = None
    for i, row in enumerate(SCENES):
        fade = 22 if row[2] != "outro" else 44
        for j, frame in enumerate(render_scene(row)):
            if i == 0 and j == 30:
                cv2.imwrite(str(OUT / "Mov-Overview-Lipatti-Cover.jpg"), frame, [cv2.IMWRITE_JPEG_QUALITY, 95])
            if prev is not None and j < fade:
                w = ease((j + 1) / fade)
                frame = cv2.addWeighted(prev, 1 - w, frame, w, 0)
            if total >= total_target - 60:
                frame = cv2.convertScaleAbs(frame, alpha=ease((total_target - 1 - total) / 60))
            if frame is not last:
                last_data = cv2.cvtColor(frame, cv2.COLOR_BGR2YUV_I420)
                last = frame
            enc.stdin.write(last_data.data)
            total += 1
        prev = frame
        assert total == round(row[1] * FPS), f"scene {i}: {total} != {round(row[1] * FPS)}"
        print(f"scene {i:02d}/{len(SCENES)-1}: {total} frames ({total/FPS:.2f}s)", flush=True)
    enc.stdin.close()
    assert enc.wait() == 0, "ffmpeg encode failed"

    chapters = [
        (0.0, "Mov. 跨平台古典音乐播放器"),
        (7.20, "多平台统一队列与分 P 选集"),
        (34.70, "长录音乐章与时间戳直跳"),
        (44.20, "多平台聚合搜索与古典推荐"),
        (61.00, "智能歌单：离线归类与按作品找回"),
        (82.40, "双端实听时长统计与睡眠定时"),
        (100.88, "跨设备「在此继续」与加密同步"),
        (120.80, "Android 性能实测"),
        (131.60, "社区支持与未来方向"),
        (140.20, "Mov. & GitHub"),
    ]
    meta = ";FFMETADATA1\n"
    for i, (t, s) in enumerate(chapters):
        end = chapters[i + 1][0] if i + 1 < len(chapters) else SCENES[-1][1]
        meta += f"[CHAPTER]\nTIMEBASE=1/1000\nSTART={round(t * 1000)}\nEND={round(end * 1000)}\ntitle={s}\n"
    chap_file = WORK / "chapters_v4.txt"
    chap_file.write_text(meta, encoding="utf-8")

    final_mp4 = OUT / "Mov-Overview-Lipatti.mp4"
    sp.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-i", str(raw_mp4), "-i", str(chap_file),
            "-map", "0:v:0", "-map", "0:a:0",
            "-map_metadata:g", "1:g", "-map_chapters", "1",
            "-c", "copy", "-movflags", "+faststart",
            "-metadata", "title=Mov. 古典乐迷的音乐播放器",
            "-metadata", "comment=J. S. Bach · Partita No. 1, BWV 825 · V. Menuet I & II | Piano: Dinu Lipatti (1950 Geneva)",
            str(final_mp4),
        ],
        check=True,
    )
    sp.run(
        [
            "ffprobe", "-v", "error",
            "-show_entries", "format=duration,size:format_tags:stream=codec_name,width,height,nb_frames,duration,avg_frame_rate",
            "-of", "json", str(final_mp4),
        ],
        check=True,
    )
    sp.run(
        [
            "ffmpeg", "-v", "error", "-xerror", "-i", str(final_mp4),
            "-map", "0:v:0", "-vf", "fps=1/3,scale=320:180,tile=5x10",
            "-frames:v", "1", "-q:v", "2", "-y", str(WORK / "check_v4.jpg"),
            "-map", "0:v:0", "-map", "0:a:0", "-f", "null", "-",
        ],
        check=True,
    )
    print("DONE ->", final_mp4, flush=True)


if __name__ == "__main__":
    if "preview" in sys.argv:
        build_gallery()
    else:
        encode_and_pack()
