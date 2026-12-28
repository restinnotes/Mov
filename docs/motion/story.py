"""Mov. alternate edit. Uses only local footage and the existing piano track.
Run python docs/motion/story.py --proof or python docs/motion/story.py.
All edit and cue times are absolute seconds, media times are local seconds.
"""

from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass
from functools import lru_cache
import argparse
import subprocess as sp
import numpy as np
import cv2
import math


from PIL import Image, ImageDraw
import skia as sk
import film as f

cv2.setNumThreads(1)

OUT = f.REPO / "dist" / "mov-story"
OUT.mkdir(exist_ok=True, parents=True)
CACHE = f.REPO / ".tmp" / "story-render"
CACHE.mkdir(exist_ok=True, parents=True)
FPS, W, H = 30, 1600, 900
RGB = sk.kRGBA_8888_ColorType
P = (618, 76, 364, 788)
D = (48, 135, 1024, 641)
PART = "desktop_v2_part1.mp4"
ALL = "desktop_v2_all_pages.mp4"
FEED = "cut3_feed.mp4"
BACH = "cut3_bach.mp4"
FISCHER = "cut3_fischer.mp4"
DESK = "cut3_desk.mp4"
f.ACT_RANGES = [
    (11.5, 45.5, "01", "寻找一份录音"),
    (45.5, 119, "02", "从全集到一首曲子"),
    (119, 179, "03", "我的音乐库"),
    (179, 220.6, "04", "换个设备，接着听"),
]


@dataclass(frozen=True)
class Shot:
    start: float
    view: str
    source: str = ""
    begin: float = 0
    end: float = 0


# Two recordings tie the search results and the player to the same content.
cuts = [
    Shot(0, "intro"),
    Shot(11.5, "desk", PART, 11.55, 22.9),
    Shot(28, "desk", ALL, 69.1, 83.8),
    Shot(45.5, "phone", "cut3_home.mp4", 0.25, 10.9),
    Shot(59.5, "phone", FEED, 2.5, 13.6),
    Shot(74, "phone", FEED, 13.65, 19.95),
    Shot(82, "phone", FEED, 22.95, 26.25),
    Shot(88, "phone", FEED, 29, 31.9),
    Shot(92, "phone", BACH, 0.32, 21.9),
    Shot(119, "phone", BACH, 22, 28.8),
    Shot(129.5, "desk", ALL, 14.5, 20.9),
    Shot(137.5, "desk", PART, 25.25, 32.9),
    Shot(147, "desk", ALL, 52, 58),
    Shot(154, "phone", "cut3_stats.mp4", 0.15, 8.55),
    Shot(166, "battery"),
    Shot(179, "desk", "01_home.png"),
    Shot(186.5, "desk", ALL, 36.7, 43.2),
    Shot(195, "phone", FISCHER, 0.3, 8.5),
    Shot(205.5, "pair", DESK, 0.3, 8.6),
    Shot(220.6, "end"),
]
END = 228.6


def stop(i):
    return cuts[i + 1].start if i + 1 < len(cuts) else END


# t0, t1, side, card centre, headline, secondary line, area of interest, optional icons
notes = [
    (
        12,
        19,
        "r",
        285,
        "想听布施四重奏？",
        "搜 Busch Quartet，也会匹配中文名",
        (0.175, 0.153, 0.965, 0.345),
        "sources",
    ),
    (
        19.25,
        27.7,
        "r",
        412,
        "找到这套贝多芬",
        "这份四重奏合集长达 4 个半小时",
        (0.18, 0.39, 0.97, 0.49),
        "",
    ),
    (
        28.8,
        36.6,
        "r",
        405,
        "从想听的乐章开始",
        "同一张唱片，按章节跳转",
        (0.466, 0.348, 0.946, 0.632),
        "",
    ),
    (
        37,
        45.2,
        "r",
        640,
        "接下来听哪一首？",
        "边看唱片介绍，边选下一首",
        (0.466, 0.64, 0.95, 0.93),
        "",
    ),
    (
        46,
        50.65,
        "l",
        280,
        "关注的人又更新了",
        "首页只收录关注里的音乐区动态",
        (0.025, 0.137, 0.98, 0.473),
        "",
    ),
    (51.3, 54.4, "r", 470, "只看八桥检校", "", (0.028, 0.47, 0.975, 0.54), ""),
    (
        55.7,
        59.4,
        "l",
        347,
        "一位 UP 主，两套全集",
        "先打开柴可夫斯基，再看巴赫",
        (0.03, 0.25, 0.97, 0.415),
        "",
    ),
    (
        60.7,
        65.1,
        "r",
        265,
        "48 小时的柴可夫斯基",
        "一条投稿，收了 81 个分 P",
        (0.03, 0.168, 0.967, 0.26),
        "",
    ),
    (
        66.1,
        71,
        "l",
        445,
        "展开就是曲目表",
        "按作品编号浏览整套录音",
        (0.03, 0.382, 0.967, 0.89),
        "",
    ),
    (
        71.2,
        73.95,
        "r",
        706,
        "第 13 分 P",
        "第一交响曲《冬日之梦》",
        (0.015, 0.77, 0.985, 0.84),
        "",
    ),
    (74.9, 77.3, "l", 374, "再看这套巴赫", "", (0.022, 0.265, 0.982, 0.36), ""),
    (
        78.6,
        82,
        "r",
        404,
        "想听 BWV 982",
        "在这 32 个分 P 里搜作品号",
        (0.035, 0.371, 0.762, 0.445),
        "",
    ),
    (
        82.4,
        87.9,
        "l",
        686,
        "搜 982，只剩这一首",
        "第 20 分 P · K. Gilbert 演奏",
        (0.028, 0.837, 0.97, 0.962),
        "",
    ),
    (
        89.9,
        95.25,
        "r",
        517,
        "巴赫 · 键盘协奏曲",
        "BWV 982  ·  K. Gilbert",
        (0.045, 0.521, 0.93, 0.651),
        "",
    ),
    (
        96.7,
        101,
        "l",
        189,
        "队列里有 360 个分 P",
        "按作品分组，整套录音连在一起",
        (0.015, 0.05, 0.606, 0.133),
        "",
    ),
    (
        102.35,
        105.15,
        "r",
        209,
        "滑远了？",
        "点一下，回到正在听的曲子",
        (0.61, 0.053, 0.72, 0.128),
        "",
    ),
    (
        105.85,
        109.25,
        "l",
        257,
        "又回到第 20 分 P",
        "BWV 982",
        (0.027, 0.138, 0.973, 0.20),
        "",
    ),
    (
        112.85,
        118.35,
        "r",
        378,
        "这是谁分享的版本？",
        "右滑就能看到原投稿和评论",
        (0.034, 0.139, 0.968, 0.47),
        "",
    ),
    (
        119.35,
        122.15,
        "l",
        705,
        "想留下这个版本？",
        "",
        (0.334, 0.884, 0.455, 0.948),
        "",
    ),
    (
        123.05,
        129.2,
        "r",
        597,
        "把这一首收进歌单",
        "也可以为喜欢的演奏家新建歌单",
        (0.024, 0.329, 0.973, 0.847),
        "",
    ),
    (
        130,
        137.15,
        "r",
        336,
        "收藏放在一起",
        "本地录音和各平台的歌单都在这里",
        (0.171, 0.148, 0.967, 0.242),
        "library",
    ),
    (
        138,
        146.65,
        "r",
        406,
        "也可以让 Mov. 来整理",
        "智能歌单按作曲家、演奏者和作品归类",
        (0.172, 0.186, 0.97, 0.408),
        "",
    ),
    (
        147.5,
        153.8,
        "r",
        600,
        "最近常听哪份录音？",
        "按实际听了多久来排",
        (0.172, 0.539, 0.968, 0.889),
        "",
    ),
    (
        154.4,
        158.35,
        "l",
        316,
        "这一周，听了近 39 小时",
        "还可以按作曲家回顾",
        (0.028, 0.211, 0.978, 0.351),
        "",
    ),
    (
        159.15,
        163.5,
        "r",
        661,
        "听得最多的是巴赫",
        "7 天里，听了 14 小时 22 分",
        (0.022, 0.672, 0.976, 0.745),
        "",
    ),
    (
        179.6,
        186.25,
        "r",
        538,
        "上次听到哪儿了？",
        "桌面首页就能找到最近听过的曲子",
        (0.176, 0.535, 0.563, 0.89),
        "",
    ),
    (
        187,
        194.7,
        "r",
        349,
        "回到那套贝多芬",
        "从 1 小时 1 分 47 秒处续播",
        (0.17, 0.246, 0.968, 0.329),
        "",
    ),
    (
        195.5,
        199.45,
        "l",
        601,
        "把收藏带出门",
        "打开手机里的费舍尔歌单",
        (0.028, 0.605, 0.967, 0.701),
        "",
    ),
    (
        200.4,
        205.3,
        "r",
        282,
        "埃德温·费舍尔",
        "179 首录音，共 38 小时 7 分",
        (0.033, 0.121, 0.97, 0.258),
        "",
    ),
]
taps = [
    (14.45, 0.226, 0.375),
    (50.3, 0.77, 0.168),
    (54.35, 0.35, 0.505),
    (60.25, 0.91, 0.167),
    (64.98, 0.435, 0.201),
    (77.62, 0.454, 0.296),
    (81.8, 0.28, 0.412),
    (89.25, 0.41, 0.845),
    (104.8, 0.672, 0.091),
    (122.18, 0.397, 0.916),
    (158.4, 0.302, 0.574),
    (199.8, 0.407, 0.647),
]
swipes = [
    (95.2, "left", "左滑看队列"),
    (108.8, "right", "回到播放页"),
    (111.55, "right", "右滑看原稿"),
]


def src_path(name):
    return (f.SCOUT_DESK if name == "01_home.png" else f.CLIPS_DIR) / name


def size(s):
    if s.view == "phone":
        return 546, 1182
    if s.view == "pair":
        return 1108, 600
    return 1184, 740


@lru_cache(maxsize=14)
def still(name, t=0, w=0, h=0):
    if name.endswith(".png"):
        return sk.Image.open(str(src_path(name))).withDefaultMipmaps()
    raw = sp.check_output(
        [
            "ffmpeg",
            "-v",
            "error",
            "-ss",
            str(t),
            "-i",
            str(src_path(name)),
            "-frames:v",
            "1",
            "-vf",
            f"scale={w}:{h}:flags=lanczos,format=rgba",
            "-f",
            "rawvideo",
            "-",
        ]
    )
    return sk.Image.fromarray(np.frombuffer(raw, np.uint8).reshape(h, w, 4), RGB)


def frames(i, n):
    s = cuts[i]
    if s.end == 0:
        im = still(s.source) if s.source else None
        for _ in range(n):
            yield im
        return
    w, h = size(s)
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
        str(src_path(s.source)),
        "-filter_threads",
        "2",
        "-vf",
        f"fps={rate:.7f},scale={w}:{h}:flags=lanczos,format=rgba",
        "-frames:v",
        str(n),
        "-f",
        "rawvideo",
        "-",
    ]
    with sp.Popen(cmd, stdout=sp.PIPE) as p:
        for j in range(n):
            buf = p.stdout.read(w * h * 4)
            if not buf:
                if j < n - 10:
                    raise ValueError((s.source, j, n))
            else:
                im = sk.Image.fromarray(
                    np.frombuffer(buf, np.uint8).reshape(h, w, 4), RGB
                )
            yield im
    if p.returncode:
        raise RuntimeError(s.source)


def intro(c, t):
    # Keep the look of the existing film but lead with the two working players.
    a = f.out4(t, 0, 0.9)
    q = f.smooth(t, 0, 11.5)
    x = 28 * (1 - q)
    desk = still(ALL, 75, 1280, 800)
    phone = still("player3.png")
    f.draw_desktop_at(
        c,
        desk,
        500 + x,
        221,
        963,
        602,
        16,
        f.out4(t, 0.48, 1.3),
        0.945 + 0.055 * f.out4(t, 0.48, 1.3),
    )
    f.draw_phone_at(
        c,
        phone,
        161 - x,
        191,
        307,
        665,
        28,
        9,
        f.out4(t, 1.05, 1.2),
        0.94 + 0.06 * f.out4(t, 1.05, 1.2),
    )

    c.save()
    c.translate(800, 81)
    c.scale(0.59, 0.59)
    c.translate(-800, 0)
    f.draw_centered_lockup(c, 0, a)
    c.restore()
    f.label(
        c,
        "把各个平台的古典录音，放进自己的播放器",
        800,
        145,
        33,
        "title",
        f.GOLD,
        f.out4(t, 0.48, 0.8),
        0.5,
    )


def battery(c, t):
    a = f.in_out(t, 166, 179, 0.65, 0.7)
    f.label(c, "一听就是几个小时", 800, 171, 51, "title", f.IVORY, a, 0.5)
    f.label(c, "同一首曲子，熄屏连续播放", 800, 245, 27, "cn", f.SOFT, a, 0.5)
    f.box(c, 236, 312, 1128, 393, 29, f.CARD_BG, 0.97 * a)
    f.box(c, 236, 312, 1128, 393, 29, f.GOLD, 0.29 * a, 1.5)
    for k, (name, val, col) in enumerate(
        [("Mov.", 78.9, f.GOLD), ("B 站 · 听视频", 124.5, f.SOFT)]
    ):
        y = 399 + 93 * k
        f.label(c, name, 290, y, 25, "heavy", col, a)
        f.box(c, 490, y - 13, 575, 26, 13, f.IVORY, 0.07 * a)
        f.box(
            c,
            490,
            y - 13,
            575 * val / 124.5 * f.out4(t, 166.55 + k * 0.28, 1.5),
            26,
            13,
            col,
            a * (1 if not k else 0.5),
        )
        f.label(c, f"{val} mAh/h", 1100, y, 25, "cap", col, a)
    f.line(c, 291, 558, 1308, 558, f.SOFT, 0.15 * a, 1)
    f.label(
        c,
        "这次实测中，Mov. 每小时耗电少约 37%",
        800,
        626,
        34,
        "heavy",
        f.GOLD,
        a * f.out4(t, 168.1, 0.8),
        0.5,
    )
    f.label(
        c,
        "同机对比 B 站客户端，实际耗电随设备和使用环境而异",
        800,
        764,
        20,
        "cn",
        f.SOFT,
        a,
        0.5,
    )


def pair(c, t, im):
    f.draw_sync_bridge(c, t, 205.6, 220.55, 210)
    if t > 211.8:
        a = f.in_out(t, 211.9, 220.35)
        for rect, roi in [
            ((76, 134, 274, 594), (0.027, 0.12, 0.954, 0.26)),
            ((601, 174, 944, 511), (0.144, 0.139, 0.426, 0.336)),
        ]:
            f.draw_spotlight_in(c, *rect, *roi, a)
    f.draw_bottom_banner(
        c,
        t,
        206,
        211.3,
        "同一个 Mov. 账号",
        "手机和电脑登录同一账号，歌单可以通过云端同步",
    )
    f.draw_bottom_banner(
        c, t, 211.5, 220.4, "同一份费舍尔歌单", "两边都是 179 首录音，38 小时 7 分"
    )


# A handful of small details matter to the story. Show the actual pixels
# enlarged in the same card, so the screen stays visible behind the excerpt.
details = {
    28.8: (0.473, 0.407, 0.595, 0.529),
    82.4: (0.055, 0.902, 0.824, 0.962),
    105.85: (0.059, 0.14, 0.915, 0.201),
    159.15: (0.045, 0.681, 0.958, 0.739),
    187: (0.19, 0.252, 0.412, 0.318),
}


def excerpt(im, region):
    x, y, r, b = region
    src = f.R(
        x * im.width(), y * im.height(), (r - x) * im.width(), (b - y) * im.height()
    )

    def draw_clip(c, px, py, w, lt, a):
        h = min(116, w * src.height() / src.width())
        width = h * src.width() / src.height()
        dst = f.R(px, py, width, h)
        c.save()
        c.clipRRect(sk.RRect.MakeRectXY(dst, 8, 8), doAntiAlias=True)
        c.drawImageRect(
            im, src, dst, f.SAMPLING, f.paint(f.IVORY, a * f.out4(lt, 0.18, 0.56))
        )
        c.restore()

    return draw_clip


@lru_cache(maxsize=8)
def base(view):
    data = f.backdrop_image().toarray(colorType=RGB)
    surface = sk.Surface(data, colorType=RGB, alphaType=sk.kPremul_AlphaType)
    c = surface.getCanvas()
    blank = sk.Image.fromarray(np.zeros((8, 8, 4), np.uint8), RGB)
    if view == "phone":
        f.draw_phone(c, blank)
    elif view == "desk":
        f.draw_desktop_at(c, blank, *D)
    elif view == "pair":
        f.draw_phone_at(c, still(FISCHER, 6.5, 480, 1040), 76, 134, 274, 594, 25, 8)
        f.draw_desktop_at(c, blank, 601, 174, 944, 511, 12)
    elif view == "hero":
        intro(c, 3)
    return data


@lru_cache(maxsize=6)
def mask(w, h, r):
    y, x = np.ogrid[:h, :w]
    dx = np.maximum(0, r - np.minimum(x + 0.5, w - x - 0.5))
    dy = np.maximum(0, r - np.minimum(y + 0.5, h - y - 0.5))
    return ((dx**2 + dy**2 <= r * r) * 255).astype(np.uint8)


def place(data, im, rect, r):
    x, y, w, h = rect
    raw = np.asarray(im) if im.colorType() == RGB else im.toarray(colorType=RGB)
    cv2.copyTo(
        cv2.resize(raw, (w, h), interpolation=cv2.INTER_AREA),
        mask(w, h, r),
        data[y : y + h, x : x + w],
    )


def draw(i, t, im):
    v = cuts[i].view
    if v == "intro" and t >= 2.45:
        a = 1 + 0.018 * f.smooth(t, 2.45, 9)
        return cv2.warpAffine(
            base("hero"), cv2.getRotationMatrix2D((800, 450), 0, a), (W, H)
        )
    data = base(v).copy()
    surf = sk.Surface(data, colorType=RGB, alphaType=sk.kPremul_AlphaType)
    c = surf.getCanvas()
    c.save()
    if v == "pair":
        c.clipRect(f.R(65, 124, 296, 616), sk.ClipOp.kDifference)
    c.translate(210 * math.sin(t * 0.085), 545)
    for k, path in enumerate(f.staff_paths()):
        c.drawPath(path, f.paint(f.GOLD, 0.12 if k in (0, 4) else 0.08, 1.3))
    c.restore()
    if v == "intro":
        # Fade up the finished composition on the opening notes.
        a = f.out4(t, 0, 2.45)
        cv2.addWeighted(data, 1 - a, base("hero"), a, 0, dst=data)
    elif v == "end":
        f.draw_closing(c, 220.6 + 0.72 + (t - 220.6) * 0.91, None, None)
    else:
        f.draw_chrome(
            c, t, next(k for k, (b, e, *_) in enumerate(f.ACT_RANGES) if b <= t < e)
        )
        if v == "battery":
            battery(c, t)
        elif v == "pair":
            place(data, im, (601, 174, 944, 511), 12)
            pair(c, t, im)
        else:
            rect = P if v == "phone" else D
            place(data, im, rect, 32 if v == "phone" else 14)
            for b, e, side, y, title, sub, r, ic in notes:
                if not b <= t < e:
                    continue
                ax = r[0] if side == "l" else r[2]
                ay = (r[1] + r[3]) / 2
                f.draw_callout(
                    c,
                    t,
                    b,
                    e,
                    "left" if side == "l" else "right",
                    y,
                    title,
                    sub,
                    (ax, ay),
                    r,
                    target_rect=rect,
                    card_w=458 if v == "phone" else 444,
                    card_h=(238 if b == 28.8 else 199 if b == 187 else 181)
                    if b in details
                    else None,
                    visual_fn=excerpt(im, details[b])
                    if b in details
                    else {
                        "library": f.vis_source_icons_4,
                        "sources": f.vis_source_icons,
                    }.get(ic),
                )
            for at, x, y in taps:
                f.draw_tap_in(c, t, at, *rect, x, y)
            for start, direction, txt in swipes:
                f.draw_swipe(c, t, start, 1.1, direction, txt)
    return data


def proof():
    samples = [6] + [(b + e) / 2 for b, e, *_ in notes] + [172, 209, 216, 226]
    samples.sort()
    sheet = Image.new("RGB", (4 * 480, 290 * ((len(samples) + 3) // 4)))
    pen = ImageDraw.Draw(sheet)
    for j, t in enumerate(samples):
        i = max(k for k, s in enumerate(cuts) if s.start <= t)
        s = cuts[i]
        pos = s.begin + (s.end - s.begin) * (t - s.start) / (stop(i) - s.start)
        im = still(s.source, pos, *size(s)) if s.source else None
        frame = draw(i, t, im)
        thumb = Image.fromarray(frame).convert("RGB")
        thumb.save(CACHE / f"proof{j:02}.jpg", quality=92)
        x, y = 480 * (j % 4), 290 * (j // 4)
        sheet.paste(thumb.resize((480, 270), Image.Resampling.LANCZOS), (x, y))
        pen.text((x + 8, y + 272), f"{j:02}  {t:.1f}s")
    sheet.save(CACHE / "proof.jpg", quality=92)


def part(i):
    return CACHE / f"{i:02}.mp4"


def encode(i):
    s = cuts[i]
    start = round(s.start * FPS)
    n = round(stop(i) * FPS) - start
    cmd = [
        "ffmpeg",
        "-loglevel",
        "error",
        "-y",
        "-f",
        "rawvideo",
        "-pix_fmt",
        "rgba",
        "-s",
        "1600x900",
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
        "-crf",
        "16",
        "-threads",
        "3",
        "-preset",
        "veryfast",
        "-g",
        "60",
        str(part(i)),
    ]
    prev = None
    if i and i not in (5, 8, 9):
        p = cuts[i - 1]
        last = (
            still(p.source, max(p.begin, p.end - 0.16), *size(p)) if p.source else None
        )
        prev = draw(i - 1, s.start - 1 / FPS, last)
    with sp.Popen(cmd, stdin=sp.PIPE) as ff:
        for j, im in enumerate(frames(i, n)):
            t = (start + j) / FPS
            out = draw(i, t, im)
            if prev is not None and j < 14:
                a = f.smooth(j, 0, 14)
                cv2.addWeighted(prev, 1 - a, out, a, 0, dst=out)
            ff.stdin.write(memoryview(out))
    if ff.returncode:
        raise RuntimeError(i)
    print(f"{i:02}  {s.start:g}–{stop(i):g}  {n} frames", flush=True)


def mux():
    playlist = CACHE / "concat.txt"
    playlist.write_text(
        "".join(f"file '{part(i).name}'\n" for i in range(len(cuts))), encoding="utf-8"
    )
    metadata = ";FFMETADATA1\ntitle=Mov. · 从全集到一首曲子\n"
    chapters = [(0, 11.5, "", "Mov.")] + f.ACT_RANGES + [(220.6, END, "", "Mov.")]
    for b, e, _, label in chapters:
        metadata += f"[CHAPTER]\nTIMEBASE=1/1000\nSTART={round(b * 1000)}\nEND={round(e * 1000)}\ntitle={label}\n"
    meta = CACHE / "chapters.txt"
    meta.write_text(metadata, encoding="utf-8")
    dest = OUT / "Mov-story.mp4"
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
            "-map",
            "0:v",
            "-map",
            "1:a",
            "-map_chapters",
            "2",
            "-map_metadata",
            "2",
            "-c:v",
            "copy",
            "-af",
            "afade=t=in:d=0.18,afade=t=out:st=226:d=2.6,volume=0.94",
            "-c:a",
            "aac",
            "-b:a",
            "256k",
            "-t",
            str(END),
            "-movflags",
            "+faststart",
            dest,
        ],
        check=True,
    )
    sp.run(
        [
            "ffmpeg",
            "-loglevel",
            "error",
            "-y",
            "-ss",
            "6",
            "-i",
            dest,
            "-frames:v",
            "1",
            OUT / "cover.png",
        ],
        check=True,
    )
    print(dest)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--proof", action="store_true")
    ap.add_argument("--mux", action="store_true")
    ap.add_argument("--shots", nargs="+", type=int)
    ap.add_argument("--jobs", type=int, default=3)
    opt = ap.parse_args()
    if opt.proof:
        proof()
    else:
        if not opt.mux:
            with ProcessPoolExecutor(opt.jobs) as pool:
                list(pool.map(encode, opt.shots or range(len(cuts))))
        if not opt.shots:
            mux()
