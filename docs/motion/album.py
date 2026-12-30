"""Mov. — two edits from one set of real screen recordings.
python docs/motion/album.py [--proof] [--mux] [--only name ...]
"""

from concurrent.futures import ProcessPoolExecutor
from functools import lru_cache
from typing import NamedTuple
import argparse
import subprocess as sp
import cv2
import numpy as np
import skia as sk
from PIL import Image, ImageDraw
import story as src
import film as f

OUT = f.REPO / "dist" / "mov-album"
CACHE = f.REPO / ".tmp" / "album-edit"
for path in [OUT, CACHE]:
    path.mkdir(parents=True, exist_ok=True)
W, H, FPS = 1600, 900, 30
GOLD = 0xFFFFCA87
CREAM = 0xFFFFF6E7
FAINT = 0xFFDFD3C6
RGB = sk.kRGBA_8888_ColorType
A = src.ALL
B = src.PART
L = "cut3_library.mp4"
OPUS = "cut3_opus.mp4"
WORKS = "cut3_works.mp4"


class Scene(NamedTuple):
    name: str
    seconds: float
    view: str
    source: str
    begin: float
    end: float
    first: str
    second: str = ""
    detail: str = ""
    long: bool = False


# Headlines describe the product. Track titles, accounts and counts only appear in the actual UI.
scenes = [
    Scene(
        "library",
        11.5,
        "excerpt",
        L,
        3.12,
        7.15,
        "不同平台的录音",
        "同一个音乐库",
        "在线收藏和本地文件，放在一起听",
    ),
    Scene(
        "sources",
        9,
        "desktop",
        A,
        13.6,
        21.5,
        "在线收藏、本地歌单，按来源浏览",
        long=True,
    ),
    Scene(
        "search",
        13.5,
        "search",
        B,
        11.55,
        22.8,
        "跨平台找录音",
        "只搜一次",
        "中英文名称一起查，结果按来源分开",
    ),
    Scene(
        "versions",
        10,
        "excerpt",
        "android_v2_02_parts_explore.mp4",
        20.8,
        28.9,
        "搜作品号",
        "找不同演奏版本",
        long=True,
    ),
    Scene(
        "updates",
        11,
        "desktop",
        "01_home.png",
        0,
        0,
        "首页只看关注里的音乐区更新",
        long=True,
    ),
    Scene(
        "open",
        8,
        "excerpt",
        OPUS,
        0.65,
        5.95,
        "B 站视频合集",
        "展开就是曲目表",
        "按曲名或分 P 编号搜索",
    ),
    Scene("collect", 9, "excerpt", OPUS, 9.75, 20.25, "挑出喜欢的曲目", "单独收进歌单"),
    Scene(
        "organize",
        9,
        "excerpt",
        L,
        5.65,
        10.97,
        "本地的录音",
        "也能按作品整理",
        long=True,
    ),
    Scene(
        "smart",
        10,
        "desktop",
        B,
        25.3,
        33,
        "从自己的收藏里，发现常听的演奏家",
        long=True,
    ),
    Scene(
        "catalog",
        10.5,
        "excerpt",
        WORKS,
        0.4,
        5.95,
        "听过的录音",
        "自动归成歌单",
        "按作曲家、演奏者或作品浏览",
    ),
    Scene(
        "takes", 10, "excerpt", WORKS, 7.5, 13.6, "同一部作品", "不同演奏放在一起", ""
    ),
    Scene("queue", 12.5, "phone", src.BACH, 0.2, 7.05, "按作品分组", "乐章依次播放"),
    Scene(
        "locate",
        11,
        "excerpt",
        src.BACH,
        7.32,
        13.65,
        "队列再长",
        "也能回到当前曲目",
        long=True,
    ),
    Scene(
        "source",
        9,
        "phone",
        src.BACH,
        14.68,
        21.0,
        "听着音乐",
        "随时翻看原稿",
        "简介和评论就在播放页旁边",
        True,
    ),
    Scene("desk", 12, "desktop", A, 69.15, 80.6, "在电脑上，乐章和队列同屏展开"),
    Scene(
        "chapter", 9, "zoom", A, 72.4, 80.5, "点选章节", "直接听想听的乐章", long=True
    ),
    Scene(
        "recent",
        10,
        "zoom",
        A,
        36.9,
        43.7,
        "没听完的录音",
        "从上次停下的地方续播",
        long=True,
    ),
    Scene(
        "stats",
        10,
        "excerpt",
        "cut3_stats.mp4",
        0.3,
        7,
        "按聆听时长",
        "回顾听过的音乐",
        "也能按作曲家和演奏者查看",
        True,
    ),
    Scene("power", 8, "power", "", 0, 0, "长时间听音乐", "熄屏更省电", long=True),
    Scene(
        "mobile",
        10,
        "phone",
        src.FISCHER,
        0.28,
        8.4,
        "出门带上",
        "自己的音乐库",
        long=True,
    ),
    Scene("together", 17.6, "duo", src.DESK, 0.22, 8.65, "手机和电脑，共用一份歌单"),
    Scene("end", 8, "end", "", 0, 0, "为古典乐迷打造的跨端播放器"),
]
short = [s for s in scenes if not s.long]


def duration(seq):
    return round(sum(x.seconds for x in seq), 2)


assert duration(short) == 112.6 and duration(scenes) == 228.6


def res(s):
    if s.view == "duo":
        return 1236, 670
    if s.view in ("search", "desktop", "zoom"):
        return 1346, 842
    if s.view == "phone":
        return 460, 996
    return 800, 1732


def frame_source(s):
    n = round(s.seconds * FPS)
    if s.end == 0:
        im = load(s.source) if s.source else None
        for _ in range(n):
            yield im
        return
    w, h = res(s)
    rate = n / (s.end - s.begin)
    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-threads",
        "2",
        "-ss",
        str(s.begin),
        "-i",
        src.src_path(s.source),
        "-filter_threads",
        "2",
        "-vf",
        f"fps={rate:.7f},scale={w}:{h}:flags=lanczos,format=rgb24",
        "-frames:v",
        str(n),
        "-f",
        "rawvideo",
        "-",
    ]
    with sp.Popen(cmd, stdout=sp.PIPE) as p:
        for i in range(n):
            raw = p.stdout.read(w * h * 3)
            if not raw:
                if i < n - 12:
                    raise ValueError((s.name, i))
            else:
                im = np.frombuffer(raw, np.uint8).reshape(h, w, 3)
            yield im
    if p.returncode:
        raise RuntimeError(s.name)


@lru_cache(10)
def load(name):
    return np.asarray(Image.open(src.src_path(name)).convert("RGB"))


def canvas(data):
    return sk.Surface(data, colorType=RGB, alphaType=sk.kPremul_AlphaType)


def txt(c, value, x, y, px, face="title", color=CREAM, a=1, align=0):
    f.label(c, value, x, y, px, face, color, a, align)


@lru_cache(6)
def paper(tone):
    # Grooves, paper grain and a soft band of reflected light.
    y, x = np.mgrid[:H, :W].astype(np.float32)
    cx, cy = (1202, 459) if tone != 3 else (800, 460)
    r = np.hypot(x - cx, y - cy)
    a = np.arctan2(y - cy, x - cx)
    weights = np.exp(-((x - cx) ** 2 / 710000 + (y - cy) ** 2 / 520000))
    low = np.exp(-((x - 90) ** 2 / 530000 + (y - 855) ** 2 / 195000))
    col = np.array(
        [(103, 61, 36), (46, 71, 79), (93, 53, 55), (74, 52, 36)][tone], np.float32
    )
    rgb = (
        np.array([16, 14, 14], np.float32)
        + weights[..., None] * col
        + low[..., None] * np.array([19, 10, 5], np.float32)
    )
    band = (0.5 + 0.5 * np.cos(2 * a - 1.7)) ** 7
    groove = np.clip((650 - r) / 65, 0, 1) * np.clip((r - 290) / 60, 0, 1)
    light = (band * 15 + (1 + band * 2) * np.sin(r * 1.55) * 2.1) * groove
    rgb += (light + np.random.default_rng(11).normal(0, 1.35, (H, W)))[..., None]
    arr = cv2.cvtColor(np.clip(rgb, 0, 255).astype(np.uint8), cv2.COLOR_RGB2RGBA)
    sf = canvas(arr)
    c = sf.getCanvas()
    for rad, alpha in [(617, 0.13), (612, 0.12), (505, 0.10), (397, 0.14), (393, 0.1)]:
        f.circle(c, cx, cy, rad, GOLD, alpha, 1.2)
    return arr


def brand(c, x=89, y=73, a=1):
    c.drawImageRect(
        f.get_icon_img(), f.R(x, y - 22, 44, 44), f.SAMPLING, f.paint(CREAM, a)
    )
    txt(c, "Mov.", x + 56, y, 45, "serif", CREAM, a)


def title(c, s, t):
    x = 91
    brand(c)
    if s.name == "library":
        f.line(c, x + 182, 59, x + 182, 87, GOLD, 0.46, 1.3)
        txt(c, "古典音乐播放器", x + 208, 73, 23, "cn", FAINT)
    w = 645 if s.view in ("phone", "excerpt") else 515
    fs = min(71 if s.view != "phone" else 74, int(w / max(len(s.first), len(s.second))))
    y = 373 if s.detail else 394
    q = f.out4(t, 0, 0.72)
    p = f.out4(t, 0.4, 0.85)
    if s.name == "library":
        q = 1
        p = 0.82 + 0.18 * p
    txt(c, s.first, x, y + 15 * (1 - q), fs, "title", CREAM, q)
    txt(c, s.second, x, y + fs * 1.43 + 18 * (1 - p), fs, "title", GOLD, p)
    if s.detail:
        txt(c, s.detail, x, y + fs * 1.43 + 84, 27, "cn", FAINT, f.out4(t, 1.1, 0.85))
    if s.name in ("library", "search"):
        icons = (
            ("bilibili", "netease", "youtube", "local")
            if s.name == "library"
            else ("bilibili", "netease", "youtube")
        )
        for j, name in enumerate(icons):
            f.draw_icon_badge(
                c,
                name,
                x + 29 + 77 * j,
                666,
                36,
                f.out4(t, 0.5 + 0.14 * j, 0.75),
                True,
                0xFF281F19,
            )
    if s.view == "phone":
        f.line(c, x, 650, x + 115, 650, GOLD, 0.44, 1.4)


def panel(data, rect, r):
    x, y, w, h = rect
    sf = canvas(data)
    c = sf.getCanvas()
    for i in range(5):
        e = i * 6 + 4
        f.box(c, x - e, y + 9 - e * 0.45, w + 2 * e, h + e, r + e, 0xFF000000, 0.055)
    f.box(c, x - 3, y - 3, w + 6, h + 6, r + 3, 0xFF13110F, 1)
    f.box(c, x - 3, y - 3, w + 6, h + 6, r + 3, GOLD, 0.35, 1.4)


def put(data, im, rect, r, ox=0.5, oy=0.5, scale=1):
    x, y, w, h = rect
    ih, iw = im.shape[:2]
    zoom = max(w / iw, h / ih) * scale
    sx = min(max(ox * iw - w / (2 * zoom), 0), max(0, iw - w / zoom))
    sy = min(max(oy * ih - h / (2 * zoom), 0), max(0, ih - h / zoom))
    M = np.float32([[zoom, 0, -sx * zoom], [0, zoom, -sy * zoom]])
    pix = cv2.warpAffine(
        im, M, (w, h), flags=cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE
    )
    cv2.copyTo(
        cv2.cvtColor(pix, cv2.COLOR_RGB2RGBA),
        src.mask(w, h, r),
        data[y : y + h, x : x + w],
    )
    return sx, sy, zoom


def focus(c, rect, trans, im, roi, a):
    if a < 0.01:
        return
    sx, sy, z = trans
    w, h = im.shape[1], im.shape[0]
    x, y, r, b = roi
    c.save()
    c.clipRect(f.R(*rect))
    xx, yy = rect[0] + (x * w - sx) * z, rect[1] + (y * h - sy) * z
    ww, hh = w * (r - x) * z, h * (b - y) * z
    f.box(c, xx, yy, ww, hh, 12, GOLD, 0.07 * a)
    f.box(c, xx, yy, ww, hh, 12, GOLD, 0.8 * a, 2.2)
    c.restore()


def layout(s):
    if s.view == "excerpt":
        return (776, 88, 724, 724), 31
    if s.view == "phone":
        return (939, 46, 373, 808), 32
    if s.view == "desktop":
        return (223, 143, 1154, 722), 17
    if s.view in ("search", "zoom"):
        return (669, 109, 874, 682), 23
    if s.view == "duo":
        return (403, 205, 1122, 607), 16
    return None, 0


@lru_cache(6)
def backdrop(s):
    idx = scenes.index(s)
    tone = 0 if idx < 7 else 1 if idx < 13 else 2 if idx < 19 else 3
    data = paper(tone).copy()
    rect, r = layout(s)
    if rect:
        panel(data, rect, r)
    if s.view == "duo":
        left = (74, 169, 298, 646)
        panel(data, left, 27)
        put(data, load("fischer3.png"), left, 27)
    return data


def excerpt(c, s, t, data, im, rect, r):
    # Camera centre is in native screen coordinates. The bottom sheet moves up
    # when the list opens, and down again when only the search hit is left.
    u = t / s.seconds
    k = f.smooth
    pos = {
        "library": 0.342 + 0.119 * k(t, 0.25, 8.9),
        "open": 0.308 + 0.19 * k(t, 2, 1.45) + 0.033 * u,
        "collect": 0.835 - 0.047 * k(t, 2, 1.3) - 0.299 * k(t, 6.32, 1.2),
        "organize": 0.39 + 0.079 * k(t, 2, 4),
        "versions": 0.364 + 0.19 * k(t, 3, 4),
        "catalog": 0.567 + 0.025 * u,
        "takes": 0.34 + 0.21 * k(t, 3.4, 5.7),
        "locate": 0.355 - 0.21 * k(t, 4.3, 1.6),
        "stats": 0.313 + 0.26 * k(t, 2.9, 2.2),
    }[s.name]
    trans = put(data, im, rect, r, 0.5, pos, 1 + 0.023 * k(t, 0, s.seconds))
    if s.name == "open":
        focus(c, rect, trans, im, (0.04, 0.378, 0.96, 0.444), f.in_out(t, 4.05, 7.94))
    if s.name == "takes":
        focus(c, rect, trans, im, (0.024, 0.166, 0.976, 0.433), f.in_out(t, 0.75, 4.75))
    if s.name == "catalog":
        focus(c, rect, trans, im, (0.027, 0.46, 0.653, 0.527), f.in_out(t, 1.3, 7.9))
    if s.name == "collect":
        focus(c, rect, trans, im, (0.026, 0.893, 0.975, 0.957), f.in_out(t, 0.3, 1.97))


def render(s, t, im):
    data = backdrop(s).copy()
    sf = canvas(data)
    c = sf.getCanvas()
    rect, r = layout(s)
    u = f.smooth(t, 0, s.seconds)
    if s.view == "desktop":
        brand(c, 69, 71)
        txt(
            c,
            s.first,
            835,
            76 + 8 * (1 - f.out4(t, 0, 0.66)),
            43,
            "title",
            CREAM,
            f.out4(t, 0, 0.75),
            0.5,
        )
        tr = put(data, im, rect, r)
        roi = {
            "sources": (0.17, 0.14, 0.963, 0.24),
            "desk": (0.47, 0.353, 0.93, 0.635),
            "updates": (0.174, 0.121, 0.568, 0.51),
            "smart": (0.17, 0.176, 0.963, 0.346),
        }
        focus(
            c, rect, tr, im, roi[s.name], f.in_out(t, 1.8, s.seconds - 1.2, 0.75, 0.85)
        )
    elif s.view == "duo":
        brand(c, 69, 77)
        txt(c, s.first, 839, 80, 47, "title", CREAM, f.out4(t, 0.04, 0.75), 0.5)
        tr = put(data, im, rect, r)
        f.draw_icon_row(
            c,
            ("android", "windows", "macos", "linux"),
            965,
            155,
            25,
            21,
            t,
            0.93,
            False,
        )
        if t > 7:
            a = f.in_out(t, 7.4, 16, 0.85, 0.9)
            focus(c, rect, tr, im, (0.145, 0.142, 0.408, 0.342), a)
            f.draw_spotlight_in(c, 74, 169, 298, 646, 0.035, 0.125, 0.962, 0.26, a)
        txt(
            c,
            "登录同一账号，同步歌单和聆听记录",
            800,
            858,
            25,
            "cn",
            FAINT,
            f.out4(t, 3.3, 1.1),
            0.5,
        )
    elif s.view == "end":
        f.draw_centered_lockup(c, 292, f.out4(t, 0, 0.87))
        txt(c, s.first, 800, 425, 43, "title", GOLD, f.out4(t, 0.32, 0.85), 0.5)
        f.draw_icon_row(
            c, ("android", "windows", "macos", "linux"), 800, 539, 32, 24, t - 0.6, 1
        )
        txt(
            c, "mov-download.pages.dev", 800, 649, 32, "cap", CREAM, f.out4(t, 1, 0.85), 0.5
        )
        txt(
            c,
            "Artur Schnabel    ·    Beethoven, Piano Sonata No. 30 in E major, Op. 109    /    I",
            800,
            820,
            19,
            "serif",
            FAINT,
            0.8 * f.out4(t, 1.4, 0.8),
            0.5,
        )
    else:
        title(c, s, t)
        if s.view == "excerpt":
            excerpt(c, s, t, data, im, rect, r)
        elif s.view == "phone":
            put(data, im, rect, r)
            if s.name == "queue":
                for j in range(3):
                    p = f.in_out(t, 4.35 + j * 0.085, 5.9 + j * 0.085, 0.24, 0.5)
                    f.circle(
                        c,
                        1234 - 222 * f.smooth(t, 4.65 + j * 0.085, 0.9),
                        455,
                        8 - j * 1.7,
                        CREAM,
                        p * (1 - j * 0.25),
                    )
        elif s.view == "search":
            tr = put(data, im, rect, r, 0.52, 0.385, 1.16 + 0.067 * u)
            focus(c, rect, tr, im, (0.177, 0.155, 0.77, 0.334), f.in_out(t, 0.8, 6.25))
        elif s.view == "zoom":
            if s.name == "chapter":
                put(data, im, rect, r, 0.706, 0.48, 1.56 + 0.07 * u)
            else:
                put(data, im, rect, r, 0.439, 0.378, 1.35 + 0.085 * u)
        else:
            f.box(c, 770, 165, 720, 570, 28, 0xFF1C1511, 0.95)
            txt(c, "熄屏连播耗电", 826, 232, 30, "heavy")
            for j, (key, val) in enumerate([("Mov.", 78.9), ("B 站 · 听视频", 124.5)]):
                y = 321 + j * 130
                txt(c, key, 826, y, 24, "cn")
                txt(c, str(val) + " mAh/h", 1430, y, 24, "cap", CREAM, 1, 1)
                f.box(c, 826, y + 35, 600, 18, 9, CREAM, 0.12)
                f.box(
                    c,
                    826,
                    y + 35,
                    600 * val / 124.5 * f.out4(t, 0.35 + j * 0.25, 1.65),
                    18,
                    9,
                    GOLD if not j else FAINT,
                    0.91,
                )
            txt(
                c,
                "本次实测，耗电少约 37%",
                826,
                595,
                32,
                "heavy",
                GOLD,
                f.out4(t, 2, 0.6),
            )
            txt(c, "同机同曲对比，耗电随设备及使用环境而异", 826, 662, 21, "cn", FAINT)
    return data


def sample(s, t):
    if s.end:
        pos = s.begin + (s.end - s.begin) * t / s.seconds
        try:
            im = np.asarray(src.still(s.source, pos, *res(s)))[:, :, :3]
        except ValueError:
            # ADB variable frame rate clips may have no samples after the last UI change.
            w, h = res(s)
            raw = sp.check_output(
                [
                    "ffmpeg",
                    "-v",
                    "error",
                    "-i",
                    src.src_path(s.source),
                    "-vf",
                    f"fps=30,tpad=stop_mode=clone:stop_duration=3,trim=start={pos:.4f},scale={w}:{h},format=rgb24",
                    "-frames:v",
                    "1",
                    "-f",
                    "rawvideo",
                    "-",
                ]
            )
            im = np.frombuffer(raw, np.uint8).reshape(h, w, 3)
    else:
        im = load(s.source) if s.source else None
    return render(s, t, im)


def proof():
    sheet = Image.new("RGB", (4 * 464, 6 * 280))
    pen = ImageDraw.Draw(sheet)
    for j, s in enumerate(scenes):
        im = Image.fromarray(sample(s, s.seconds * 0.56)).convert("RGB")
        im.save(CACHE / (s.name + ".jpg"), quality=92)
        x = j % 4 * 464
        y = j // 4 * 280
        sheet.paste(im.resize((464, 261), Image.Resampling.LANCZOS), (x, y))
        pen.text((x + 5, y + 262), s.name)
    sheet.save(CACHE / "proof.jpg", quality=94)


# Each segment includes a short dissolve from the real final image of its
# predecessor. Two cuts share the same encoded segments wherever possible.
def order(seq):
    return list(zip([None] + seq[:-1], seq))


def target(pair):
    p, s = pair
    return CACHE / ((p.name if p else "in") + "-" + s.name + ".mp4")


def encode(pair):
    p, s = pair
    pre = sample(p, p.seconds - 0.16) if p else None
    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-y",
        "-f",
        "rawvideo",
        "-s",
        "1600x900",
        "-pix_fmt",
        "rgba",
        "-r",
        "30",
        "-i",
        "-",
        "-filter_threads",
        "2",
        "-vf",
        "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
        "-colorspace",
        "bt709",
        "-color_trc",
        "bt709",
        "-color_primaries",
        "bt709",
        "-c:v",
        "libx264",
        "-threads",
        "2",
        "-crf",
        "16",
        "-preset",
        "veryfast",
        "-g",
        "60",
        target(pair),
    ]
    with sp.Popen(cmd, stdin=sp.PIPE) as ff:
        for j, im in enumerate(frame_source(s)):
            frame = render(s, j / FPS, im)
            if pre is not None and j < 16:
                a = f.smooth(j, 0, 16)
                cv2.addWeighted(pre, 1 - a, frame, a, 0, dst=frame)
            ff.stdin.write(memoryview(frame))
    if ff.returncode:
        raise RuntimeError(s.name)
    print(target(pair).name, flush=True)


def mux(seq):
    tag = "full" if seq == scenes else "short"
    playlist = CACHE / (tag + ".txt")
    playlist.write_text(
        "".join("file '" + target(z).name + "'\n" for z in order(seq)), encoding="utf-8"
    )
    meta = CACHE / (tag + ".meta")
    marks = {
        "library": "统一音乐库",
        "search": "跨平台搜索",
        "open": "从合集收藏单曲",
        "catalog": "智能歌单与不同演奏版本",
        "queue": "按作品聆听",
        "together": "跨设备同步",
        "end": "Mov.",
    }
    chapters = []
    t = 0
    for s in seq:
        if s.name in marks:
            chapters.append((round(t * 1000), marks[s.name]))
        t += s.seconds
    chapters.append((round(t * 1000), ""))
    meta.write_text(
        ";FFMETADATA1\ntitle=Mov. · 古典音乐播放器\n"
        + "".join(
            f"[CHAPTER]\nTIMEBASE=1/1000\nSTART={a}\nEND={b}\ntitle={label}\n"
            for (a, label), (b, _) in zip(chapters, chapters[1:])
        ),
        encoding="utf-8",
    )
    # Join two low-level rests of the existing performance, leaving the final decay intact.
    mix = (
        "[1:a]asplit=2[a][b];[a]atrim=0:62.9,asetpts=PTS-STARTPTS[x];[b]atrim=178.1:228.6,asetpts=PTS-STARTPTS[y];[x][y]acrossfade=d=0.8:c1=qsin:c2=qsin"
        if seq == short
        else "[1:a]atrim=0:228.6"
    )
    mix += f",volume=0.94,afade=t=in:d=0.12,afade=t=out:st={duration(seq) - 2.3}:d=2.3[track]"
    dest = OUT / ("Mov-" + tag + ".mp4")
    sp.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-y",
            "-f",
            "concat",
            "-safe",
            "0",
            "-i",
            playlist,
            "-i",
            f.CLIPS_DIR / "schnabel_op109_m1_bgm.wav",
            "-f",
            "ffmetadata",
            "-i",
            meta,
            "-filter_complex",
            mix,
            "-map",
            "0:v",
            "-map",
            "[track]",
            "-map_chapters",
            "2",
            "-map_metadata",
            "2",
            "-c:v",
            "copy",
            "-c:a",
            "aac",
            "-b:a",
            "256k",
            "-movflags",
            "+faststart",
            dest,
        ],
        check=True,
    )
    print(dest, flush=True)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--resume", action="store_true")
    ap.add_argument("--proof", action="store_true")
    ap.add_argument("--mux", action="store_true")
    ap.add_argument("--only", nargs="+")
    ap.add_argument("--jobs", type=int, default=4)
    opt = ap.parse_args()
    if opt.proof:
        proof()
    else:
        with ProcessPoolExecutor(opt.jobs) as workers:
            done = set()
            for seq in (short, scenes):
                tasks = []
                for pair in order(seq):
                    if pair in done:
                        continue
                    done.add(pair)
                    if opt.only and not any(x and x.name in opt.only for x in pair):
                        continue
                    if opt.resume and target(pair).exists():
                        continue
                    if not opt.mux:
                        tasks.append(pair)
                list(workers.map(encode, tasks))
                mux(seq)
