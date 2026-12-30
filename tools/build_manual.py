"""Run python tools/build_manual.py [--check] after editing docs/MOV_*.md.
Requires markdown-it-py 4.2.0.

Generates platform-tailored offline help bundles (Chinese + English) from Markdown sources:
  - website/help/                    Full dual-platform Chinese HTML + CSS + screenshots (Web)
  - website/help/en/                 Full dual-platform English HTML referencing ../manual.css & ../*.webp (Web)
  - desktop/src/assets/manual/       Windows-only Chinese HTML + CSS + desktop screenshots (Windows)
  - desktop/src/assets/manual/en/    Windows-only English HTML referencing basename *.webp (Windows)
  - app/src/main/assets/manual/      Android-only structured manual.json & manual_en.json + phone screenshots (Android)

Supported Markdown directive blocks:
  ::: android        Shown in Android and Web
  ::: windows        Shown in Windows and Web
  ::: web            Shown only in Web
  ::: only android   Shown only in Android
  ::: only windows   Shown only in Windows
  :::                Closes directive block
"""
import argparse
import json
import re
import shutil
import struct
from html import escape
from pathlib import Path

from markdown_it import MarkdownIt

ROOT = Path(__file__).resolve().parents[1]
DOCS_DIR = ROOT / "docs"
WEB_OUT = ROOT / "website/help"
DESKTOP_OUT = ROOT / "desktop/src/assets/manual"
ANDROID_OUT = ROOT / "app/src/main/assets/manual"
SITE_ORIGIN = "https://mov-download.pages.dev/"
SITE_ORIGIN_EN = "https://mov-download.pages.dev/en/"

CONTENT_PAGES = ("guide", "advanced", "faq", "privacy")

LOCALES = {
    "zh": {
        "html_lang": "zh-CN",
        "site_origin": SITE_ORIGIN,
        "pages": {
            "guide": ("MOV_GUIDE.md", "功能与操作"),
            "advanced": ("MOV_ADVANCED.md", "账号与同步"),
            "faq": ("MOV_FAQ.md", "常见问题"),
            "features": ("MOV_FEATURES.md", "功能与操作"),
            "privacy": ("MOV_DISCLOSURE.md", "隐私与联网"),
        },
        "nav_tabs": [
            ("guide", "功能与操作"),
            ("advanced", "账号与同步"),
            ("faq", "常见问题"),
            ("privacy", "隐私与联网"),
        ],
        "title_suffix": "｜Mov. 帮助",
        "kicker": "Mov. 帮助文档",
        "nav_aria": "帮助文档",
        "brand_aria": "Mov. 官网",
        "jump_aria": "本页章节",
        "toc_aria": "本页目录",
        "toc_label": "本页目录",
        "zoom_prefix": "放大图片：",
        "back_top": "回到顶部 ↑",
        "site_link": "Mov. 官网 ↗",
        "next_map": {
            "guide": '<a href="advanced.html">下一篇：账号与同步 →</a>',
            "advanced": '<a href="faq.html">下一篇：常见问题 →</a>',
            "faq": '<a href="privacy.html">下一篇：隐私与联网 →</a>',
            "privacy": '<a href="guide.html">返回：功能与操作 →</a>',
        },
        "privacy_default_lead": "<p>直连各音乐平台，无第三方统计 SDK。</p>",
        "features_heading": "功能说明已并入「功能与操作」",
        "features_body": "帮助文档已按功能与操作、账号与同步、常见问题、隐私与联网整理。",
        "features_button": "进入功能与操作 →",
        "web_lang_switch": lambda page: (
            f'<a class="manual-lang" href="en/{page}.html" lang="en" aria-label="Switch to English">EN</a>'
        ),
    },
    "en": {
        "html_lang": "en",
        "site_origin": SITE_ORIGIN_EN,
        "pages": {
            "guide": ("MOV_GUIDE_EN.md", "Features & Guide"),
            "advanced": ("MOV_ADVANCED_EN.md", "Accounts & Sync"),
            "faq": ("MOV_FAQ_EN.md", "FAQ"),
            "features": ("MOV_FEATURES_EN.md", "Features & Guide"),
            "privacy": ("MOV_DISCLOSURE_EN.md", "Privacy & Network"),
        },
        "nav_tabs": [
            ("guide", "Features & Guide"),
            ("advanced", "Accounts & Sync"),
            ("faq", "FAQ"),
            ("privacy", "Privacy & Network"),
        ],
        "title_suffix": " | Mov. Help",
        "kicker": "Mov. Help",
        "nav_aria": "Help documentation",
        "brand_aria": "Mov. Website",
        "jump_aria": "Sections on this page",
        "toc_aria": "Table of contents",
        "toc_label": "On this page",
        "zoom_prefix": "Zoom image: ",
        "back_top": "Back to top ↑",
        "site_link": "Mov. Website ↗",
        "next_map": {
            "guide": '<a href="advanced.html">Next: Accounts &amp; Sync →</a>',
            "advanced": '<a href="faq.html">Next: FAQ →</a>',
            "faq": '<a href="privacy.html">Next: Privacy &amp; Network →</a>',
            "privacy": '<a href="guide.html">Back to: Features &amp; Guide →</a>',
        },
        "privacy_default_lead": "<p>Connects directly to each music platform with zero third-party analytics SDKs.</p>",
        "features_heading": "Features Have Moved to Features &amp; Guide",
        "features_body": "The help documentation is now organized into Features &amp; Guide, Accounts &amp; Sync, FAQ, and Privacy &amp; Network.",
        "features_button": "Go to Features &amp; Guide →",
        "web_lang_switch": lambda page: (
            f'<a class="manual-lang" href="../{page}.html" lang="zh-CN" aria-label="Switch to Chinese">中文</a>'
        ),
    },
}

md = MarkdownIt("commonmark", {"html": False}).enable("table")

ANCHOR_RE = re.compile(r"\s*\{#([a-zA-Z0-9_-]+)\}\s*$")
DIRECTIVE_OPEN_RE = re.compile(r"^:::\s*(android|windows|web|only\s+android|only\s+windows)\s*$")
DIRECTIVE_CLOSE_RE = re.compile(r"^:::\s*$")
SHOT_RE = re.compile(r"!\[(.+?)\]\(\.\./website/help/([a-z]+\.webp)\)")


def target_allows(spec: str, target: str) -> bool:
    norm = re.sub(r"\s+", " ", spec.strip())
    if norm == "android":
        return target in ("android", "web")
    if norm == "windows":
        return target in ("windows", "web")
    if norm == "web":
        return target == "web"
    if norm == "only android":
        return target == "android"
    if norm == "only windows":
        return target == "windows"
    raise ValueError(f"Unknown directive: {spec}")


def filter_for_target(source: str, target: str, filename: str) -> str:
    """Filter ::: target directive blocks for one of 'web', 'android', 'windows'."""
    out_lines: list[str] = []
    stack: list[bool] = []
    for lineno, line in enumerate(source.splitlines(), 1):
        m_open = DIRECTIVE_OPEN_RE.match(line)
        if m_open:
            spec = m_open.group(1)
            parent_ok = all(stack) if stack else True
            stack.append(parent_ok and target_allows(spec, target))
            continue
        if DIRECTIVE_CLOSE_RE.match(line):
            if not stack:
                raise ValueError(f"{filename}:{lineno}: unmatched :::")
            stack.pop()
            continue
        if not stack or all(stack):
            out_lines.append(line)
    if stack:
        raise ValueError(f"{filename}: unclosed ::: directive")
    text = "\n".join(out_lines) + "\n"
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text


def webp_dimensions(path: Path) -> tuple[int, int]:
    """Read (width, height) from a RIFF WebP header without external dependencies."""
    data = path.read_bytes()[:64]
    if len(data) < 30 or data[:4] != b"RIFF" or data[8:12] != b"WEBP":
        return (1440, 902)
    chunk = data[12:16]
    if chunk == b"VP8X" and len(data) >= 30:
        w = 1 + int.from_bytes(data[24:27], "little")
        h = 1 + int.from_bytes(data[27:30], "little")
        return (w, h)
    if chunk == b"VP8L" and len(data) >= 25:
        bits = struct.unpack_from("<I", data, 21)[0]
        w = (bits & 0x3FFF) + 1
        h = ((bits >> 14) & 0x3FFF) + 1
        return (w, h)
    if chunk == b"VP8 " and len(data) >= 30:
        w, h = struct.unpack_from("<HH", data, 26)
        return (w & 0x3FFF, h & 0x3FFF)
    return (1440, 902)


def strip_anchor(text: str, fallback: str) -> tuple[str, str]:
    m = ANCHOR_RE.search(text)
    if m:
        return ANCHOR_RE.sub("", text).strip(), m.group(1)
    return text.strip(), fallback


def normalize_links(source: str, locale: str) -> str:
    source = re.sub(r"\*\*(「[^*\n]+」)\*\*", r" **\1** ", source)
    for key, (file, _) in LOCALES[locale]["pages"].items():
        source = re.sub(
            rf"\]\({re.escape(file)}(#[a-zA-Z0-9_-]+)?\)",
            rf"]({key}.html\1)",
            source,
        )
    return source


def gallery_html(shots: list[tuple[str, str]], locale: str, img_prefix: str) -> str:
    zoom_prefix = LOCALES[locale]["zoom_prefix"]
    figures = []
    all_phone = True
    for caption, name in shots:
        img_path = WEB_OUT / name
        if not img_path.is_file():
            raise FileNotFoundError(f"Missing screenshot: {img_path}")
        shot = Path(name).stem
        w, h = webp_dimensions(img_path)
        phone = h > w
        if not phone:
            all_phone = False
        classes = f"shot-{shot}" + (" phone" if phone else " wide")
        src = f"{img_prefix}{name}"
        figures.append(
            f'<figure class="{classes}"><a href="{src}" aria-label="{escape(zoom_prefix + caption)}">'
            f'<img width="{w}" height="{h}" loading="lazy" src="{src}" alt="{escape(caption)}"></a>'
            f"<figcaption>{escape(caption)}</figcaption></figure>"
        )
    grid_cls = "manual-shots phones-only" if (shots and all_phone) else "manual-shots"
    return f'<div class="{grid_cls}">' + "".join(figures) + "</div>"


def render_markdown_html(
    source: str,
    filename: str,
    used_shots: set[str],
    locale: str,
    img_prefix: str,
) -> str:
    source = normalize_links(source, locale)
    groups: list[str] = []

    def collect(match):
        shots = SHOT_RE.findall(match[0])
        for _, name in shots:
            used_shots.add(name)
        groups.append(gallery_html(shots, locale, img_prefix))
        return f"MANUALSHOT{len(groups)}\n"

    source = re.sub(
        r"(?:^!\[.+?\]\(\.\./website/help/[a-z]+\.webp\)\n?)+",
        collect,
        source,
        flags=re.M,
    )
    tokens = md.parse(source)
    section = 0
    sub = 0
    headers: list[str] = []
    column = 0
    for i, token in enumerate(tokens):
        if token.type == "table_open":
            headers = []
        elif token.type == "th_open":
            inline_tok = tokens[i + 1]
            if inline_tok.children:
                label = "".join(c.content for c in inline_tok.children if c.type in ("text", "code_inline"))
            else:
                label = inline_tok.content.replace("`", "")
            headers.append(label)
        elif token.type == "tr_open":
            column = 0
        elif token.type == "td_open":
            token.attrSet("data-label", headers[column])
            column += 1
        elif token.type == "heading_open" and token.tag in ("h2", "h3"):
            inline = tokens[i + 1]
            if token.tag == "h2":
                section += 1
                sub = 0
                clean, anchor = strip_anchor(inline.content, f"sec-{section}")
            else:
                sub += 1
                clean, anchor = strip_anchor(inline.content, f"sec-{section}-{sub}")
            inline.content = clean
            if inline.children:
                for child in reversed(inline.children):
                    if child.type == "text":
                        child.content = ANCHOR_RE.sub("", child.content)
                        break
            token.attrSet("id", anchor)
    body = md.renderer.render(tokens, md.options, {}).replace("&lt;br&gt;", "<br>")
    for i, group in enumerate(groups, 1):
        body = body.replace(f"<p>MANUALSHOT{i}</p>", group)
    if "MANUALSHOT" in body or "../website/" in body or '.md"' in body or "**" in body or ":::" in body:
        raise ValueError(f"Check links, directives and screenshots in {filename}")
    return body


def stylize_shortcuts(table_html: str) -> str:
    def repl_td(m):
        return m.group(1) + re.sub(r"<code>(.*?)</code>", r"<kbd>\1</kbd>", m.group(2)) + m.group(3)

    return re.sub(r'(<td data-label="(?:按键|Shortcut)">)(.*?)(</td>)', repl_td, table_html, flags=re.S)


def render_accordions(content: str) -> str:
    pieces = re.split(r'<h3 id="([^"]+)">(.+?)</h3>', content)
    intro = pieces[0].strip()
    items = []
    for sub_id, sub_title, sub_body in zip(pieces[1::3], pieces[2::3], pieces[3::3]):
        items.append(
            f'<details class="fold-item" id="{sub_id}">'
            f"<summary>{sub_title}</summary>"
            f'<div class="fold-body">{sub_body.strip()}</div>'
            f"</details>"
        )
    return (f'<div class="sec-intro">{intro}</div>' if intro else "") + f'<div class="fold-list">{"".join(items)}</div>'


def build_doc_layout(
    page: str,
    title: str,
    lead: str,
    toc_items: list[tuple[str, str, list[tuple[str, str]]]],
    sections_html: list[str],
    locale: str,
) -> str:
    cfg = LOCALES[locale]
    mobile_chips = "".join(
        f'<a href="#{anchor}"><span>{idx:02d}</span>{heading}</a>'
        for idx, (anchor, heading, _) in enumerate(toc_items, 1)
    )
    hero = (
        '<header class="doc-hero">'
        '<div class="doc-hero-inner">'
        f'<div class="doc-kicker">{escape(cfg["kicker"])}</div>'
        f"<h1>{escape(title)}</h1>"
        f'<div class="doc-lead">{lead}</div>'
        f'<nav class="doc-jump-bar" aria-label="{escape(cfg["jump_aria"])}">{mobile_chips}</nav>'
        "</div>"
        "</header>"
    )

    toc_blocks = []
    for idx, (anchor, heading, subs) in enumerate(toc_items, 1):
        sub_html = ""
        if subs and page in ("guide", "advanced"):
            sub_links = "".join(f'<a class="toc-sub" href="#{sid}">{stitle}</a>' for sid, stitle in subs)
            sub_html = f'<div class="toc-sublist">{sub_links}</div>'
        toc_blocks.append(
            f'<div class="toc-group">'
            f'<a class="toc-h2" href="#{anchor}"><span class="toc-num">{idx:02d}</span><span>{heading}</span></a>'
            f"{sub_html}"
            f"</div>"
        )
    aside = (
        f'<aside class="doc-toc" aria-label="{escape(cfg["toc_aria"])}">'
        f'<div class="toc-label">{escape(cfg["toc_label"])}</div>'
        f'<nav>{"".join(toc_blocks)}</nav>'
        "</aside>"
    )

    article = (
        '<article class="doc-article">'
        f'{"".join(sections_html)}'
        '<footer class="manual-foot">'
        f'<a href="#manual-top">{escape(cfg["back_top"])}</a>'
        f'{cfg["next_map"][page]}'
        f'<a href="{cfg["site_origin"]}">{escape(cfg["site_link"])}</a>'
        "</footer>"
        "</article>"
    )
    return f'{hero}<div class="doc-shell">{aside}{article}</div>'


def build_guide_page(page: str, body: str, locale: str) -> str:
    h1_split = re.split(r"</h1>", body, maxsplit=1)
    after_h1 = h1_split[1] if len(h1_split) == 2 else body
    chunks = re.split(r'<h2 id="([^"]+)">(.+?)</h2>', after_h1)
    lead = chunks[0].strip()

    toc_items: list[tuple[str, str, list[tuple[str, str]]]] = []
    sections_html: list[str] = []

    idx = 0
    for anchor, heading, content in zip(chunks[1::3], chunks[2::3], chunks[3::3]):
        content = content.replace("<hr />", "").strip()
        if not content:
            continue
        idx += 1
        num_badge = f'<span class="sec-num">{idx:02d}</span>'

        if page == "faq":
            toc_items.append((anchor, heading, []))
            inner = render_accordions(content)
            sections_html.append(
                f'<section class="doc-section" id="{anchor}">'
                f'<div class="sec-head">{num_badge}<h2>{heading}</h2></div>'
                f"{inner}"
                f"</section>"
            )
            continue

        if anchor == "reference" or "<th" in content:
            content = stylize_shortcuts(content)

        pieces = re.split(r'<h3 id="([^"]+)">(.+?)</h3>', content)
        intro_html = f'<div class="sec-intro">{pieces[0].strip()}</div>' if pieces[0].strip() else ""
        topics = []
        sub_list = []
        for sub_id, sub_title, sub_body in zip(pieces[1::3], pieces[2::3], pieces[3::3]):
            sub_list.append((sub_id, sub_title))
            has_shots = "manual-shots" in sub_body
            has_table = "<table" in sub_body
            cls = "doc-topic"
            if has_shots:
                cls += " has-shots"
            if has_table:
                cls += " has-table"
            topics.append(
                f'<div class="{cls}" id="{sub_id}">'
                f"<h3>{sub_title}</h3>"
                f"{sub_body.strip()}"
                f"</div>"
            )
        toc_items.append((anchor, heading, sub_list))
        sections_html.append(
            f'<section class="doc-section" id="{anchor}">'
            f'<div class="sec-head">{num_badge}<h2>{heading}</h2></div>'
            f"{intro_html}"
            f'<div class="topic-stack">{"".join(topics)}</div>'
            f"</section>"
        )

    return build_doc_layout(page, LOCALES[locale]["pages"][page][1], lead, toc_items, sections_html, locale)


def build_privacy_page(body: str, locale: str) -> str:
    cfg = LOCALES[locale]
    chunks = re.split(r'<h2 id="([^"]+)">(.+?)</h2>', body)
    intro = chunks[0].split("</h1>", 1)[-1].replace("<hr />", "").strip()
    toc_items: list[tuple[str, str, list[tuple[str, str]]]] = []
    sections_html: list[str] = []

    idx = 0
    for anchor, heading, text in zip(chunks[1::3], chunks[2::3], chunks[3::3]):
        clean_heading = re.sub(r"^[一二三四五六七八九十]+、", "", heading).strip()
        text = text.replace("<hr />", "").strip()
        if not text:
            continue
        idx += 1
        toc_items.append((anchor, clean_heading, []))
        pieces = re.split(r'<h3 id="([^"]+)">(.+?)</h3>', text)
        head_part = pieces[0].strip()
        subs = []
        for sub_id, sub_title, sub_body in zip(pieces[1::3], pieces[2::3], pieces[3::3]):
            subs.append(
                f'<details class="fold-item" id="{sub_id}">'
                f"<summary>{sub_title}</summary>"
                f'<div class="fold-body">{sub_body.strip()}</div>'
                f"</details>"
            )
        card_body = f'<div class="doc-topic">{head_part}</div>' if head_part else ""
        fold_html = f'<div class="fold-list">{"".join(subs)}</div>' if subs else ""
        sections_html.append(
            f'<section class="doc-section" id="{anchor}">'
            f'<div class="sec-head"><span class="sec-num">{idx:02d}</span><h2>{clean_heading}</h2></div>'
            f"{card_body}{fold_html}"
            f"</section>"
        )

    lead = intro if intro else cfg["privacy_default_lead"]
    return build_doc_layout("privacy", cfg["pages"]["privacy"][1], lead, toc_items, sections_html, locale)


def build_features_redirect(locale: str) -> str:
    cfg = LOCALES[locale]
    return (
        '<div class="redirect-shell">'
        f'<h1>{cfg["features_heading"]}</h1>'
        f'<p>{cfg["features_body"]}</p>'
        f'<p><a class="btn-primary" href="guide.html">{cfg["features_button"]}</a></p>'
        "</div>"
    )


def render_html_page(page: str, target: str, used_shots: set[str], locale: str = "zh") -> str:
    cfg = LOCALES[locale]
    filename, title = cfg["pages"][page]
    css_href = "../manual.css" if locale == "en" else "manual.css"
    img_prefix = "../" if (locale == "en" and target == "web") else ""

    if page == "features":
        body = build_features_redirect(locale)
        extra_head = '<meta http-equiv="refresh" content="0; url=guide.html">\n<link rel="canonical" href="guide.html">\n'
    else:
        raw = (DOCS_DIR / filename).read_text(encoding="utf-8")
        filtered = filter_for_target(raw, target, filename)
        rendered = render_markdown_html(filtered, filename, used_shots, locale, img_prefix)
        if page in ("guide", "advanced", "faq"):
            body = build_guide_page(page, rendered, locale)
        else:
            body = build_privacy_page(rendered, locale)
        extra_head = ""

    active_key = "guide" if page == "features" else page
    links = []
    for key, label in cfg["nav_tabs"]:
        current = ' aria-current="page"' if key == active_key else ""
        links.append(f'<a href="{key}.html"{current}>{escape(label)}</a>')

    lang_switch = cfg["web_lang_switch"](active_key) if target == "web" else ""

    return (
        "<!doctype html>\n"
        f'<html lang="{cfg["html_lang"]}">\n'
        "<head>\n"
        '<meta charset="utf-8">\n'
        '<meta name="viewport" content="width=device-width, initial-scale=1">\n'
        '<meta name="theme-color" content="#f7f3ed" media="(prefers-color-scheme: light)">\n'
        '<meta name="theme-color" content="#171513" media="(prefers-color-scheme: dark)">\n'
        f"{extra_head}"
        f'<title>{escape(title)}{escape(cfg["title_suffix"])}</title>\n'
        f'<link rel="stylesheet" href="{css_href}">\n'
        "</head>\n"
        '<body class="manual-page">\n'
        '<main class="mov-manual" id="manual-top">\n'
        '<header class="manual-topbar">\n'
        f'  <nav class="manual-nav" aria-label="{escape(cfg["nav_aria"])}">'
        f'<a class="manual-brand" href="{cfg["site_origin"]}" aria-label="{escape(cfg["brand_aria"])}">Mov.</a>'
        f'<div class="manual-nav-links">{"".join(links)}</div>'
        f"{lang_switch}"
        "</nav>\n"
        "</header>\n"
        f"{body}\n"
        "</main>\n"
        "</body>\n"
        "</html>\n"
    )


# ── Android Structured JSON Builder ─────────────────────────────────────────

def inline_tokens_to_spans(children) -> list[dict]:
    spans: list[dict] = []
    if not children:
        return spans
    bold = False
    href: str | None = None

    def push(t: str, v: str, link: str | None = None, is_bold: bool = False):
        if not v:
            return
        if t == "text" and spans and spans[-1]["t"] == "text" and not is_bold and not link:
            spans[-1]["v"] += v
            return
        if t == "bold" and spans and spans[-1]["t"] == "bold" and not link:
            spans[-1]["v"] += v
            return
        entry: dict = {"t": t, "v": v}
        if link:
            entry["href"] = link
        if is_bold and t not in ("bold",):
            entry["b"] = True
        spans.append(entry)

    for tok in children:
        if tok.type == "strong_open":
            bold = True
        elif tok.type == "strong_close":
            bold = False
        elif tok.type == "link_open":
            href = tok.attrGet("href")
        elif tok.type == "link_close":
            href = None
        elif tok.type == "code_inline":
            push("code", tok.content, href, bold)
        elif tok.type in ("softbreak", "hardbreak"):
            push("text", " ", href, False)
        elif tok.type == "text":
            content = tok.content.replace("<br>", "\n")
            if href:
                push("link", content, href, bold)
            elif bold:
                push("bold", content)
            else:
                push("text", content)
    return spans


def parse_blocks(tokens, start: int, end: int, used_shots: set[str], groups: dict[str, list[dict]]) -> list[dict]:
    blocks: list[dict] = []
    i = start
    while i < end:
        tok = tokens[i]
        if tok.type == "paragraph_open":
            inline = tokens[i + 1]
            raw = inline.content.strip()
            if raw in groups:
                blocks.append({"type": "images", "images": groups[raw]})
            else:
                spans = inline_tokens_to_spans(inline.children)
                if spans:
                    blocks.append({"type": "paragraph", "spans": spans})
            i += 3
        elif tok.type in ("bullet_list_open", "ordered_list_open"):
            list_type = "bullets" if tok.type == "bullet_list_open" else "ordered"
            depth = 1
            j = i + 1
            items: list[list[dict]] = []
            while j < end and depth > 0:
                t = tokens[j]
                if t.type == tok.type:
                    depth += 1
                    j += 1
                elif t.type == tok.type.replace("_open", "_close"):
                    depth -= 1
                    j += 1
                elif t.type == "list_item_open" and depth == 1:
                    item_depth = 1
                    k = j + 1
                    while k < end and item_depth > 0:
                        if tokens[k].type == "list_item_open":
                            item_depth += 1
                        elif tokens[k].type == "list_item_close":
                            item_depth -= 1
                        k += 1
                    # Collect spans from paragraph(s) inside list item
                    item_spans: list[dict] = []
                    sub_idx = j + 1
                    while sub_idx < k - 1:
                        if tokens[sub_idx].type == "paragraph_open":
                            if item_spans:
                                item_spans.append({"t": "text", "v": "\n"})
                            item_spans.extend(inline_tokens_to_spans(tokens[sub_idx + 1].children))
                            sub_idx += 3
                        else:
                            sub_idx += 1
                    if item_spans:
                        items.append(item_spans)
                    j = k
                else:
                    j += 1
            if items:
                blocks.append({"type": list_type, "items": items})
            i = j
        elif tok.type == "blockquote_open":
            depth = 1
            j = i + 1
            while j < end and depth > 0:
                if tokens[j].type == "blockquote_open":
                    depth += 1
                elif tokens[j].type == "blockquote_close":
                    depth -= 1
                j += 1
            inner = parse_blocks(tokens, i + 1, j - 1, used_shots, groups)
            if inner:
                blocks.append({"type": "note", "blocks": inner})
            i = j
        elif tok.type in ("fence", "code_block"):
            blocks.append({"type": "code", "text": tok.content.rstrip("\n")})
            i += 1
        elif tok.type == "table_open":
            j = i + 1
            headers: list[str] = []
            rows: list[list[list[dict]]] = []
            current_row: list[list[dict]] = []
            in_head = False
            while j < end and tokens[j].type != "table_close":
                t = tokens[j]
                if t.type == "thead_open":
                    in_head = True
                elif t.type == "thead_close":
                    in_head = False
                elif t.type == "tr_open":
                    current_row = []
                elif t.type == "tr_close":
                    if not in_head and current_row:
                        rows.append(current_row)
                elif t.type == "th_open":
                    headers.append(tokens[j + 1].content.strip())
                    j += 2
                elif t.type == "td_open":
                    current_row.append(inline_tokens_to_spans(tokens[j + 1].children))
                    j += 2
                j += 1
            blocks.append({"type": "table", "headers": headers, "rows": rows})
            i = j + 1
        elif tok.type == "hr":
            i += 1
        else:
            i += 1
    return blocks


def build_android_page(page: str, used_shots: set[str], locale: str = "zh") -> dict:
    filename, title = LOCALES[locale]["pages"][page]
    raw = (DOCS_DIR / filename).read_text(encoding="utf-8")
    source = normalize_links(filter_for_target(raw, "android", filename), locale)
    groups: dict[str, list[dict]] = {}
    counter = 0

    def collect(match):
        nonlocal counter
        shots = SHOT_RE.findall(match[0])
        items = []
        for caption, name in shots:
            img_path = WEB_OUT / name
            if not img_path.is_file():
                raise FileNotFoundError(f"Missing screenshot: {img_path}")
            w, h = webp_dimensions(img_path)
            used_shots.add(name)
            items.append({"file": name, "caption": caption, "width": w, "height": h})
        counter += 1
        key = f"MANUALSHOT{counter}"
        groups[key] = items
        return f"{key}\n"

    source = re.sub(
        r"(?:^!\[.+?\]\(\.\./website/help/[a-z]+\.webp\)\n?)+",
        collect,
        source,
        flags=re.M,
    )
    if ":::" in source:
        raise ValueError(f"Unprocessed directive in {filename}")

    tokens = md.parse(source)
    lead = ""
    sections: list[dict] = []
    cur_sec: dict | None = None
    cur_topic: dict | None = None
    sec_num = 0
    sub_num = 0

    def flush_blocks(target_list: list[dict], buf_start: int, buf_end: int):
        if buf_end > buf_start:
            target_list.extend(parse_blocks(tokens, buf_start, buf_end, used_shots, groups))

    i = 0
    buf_start = 0
    mode = "lead"

    def commit_buffer(until: int):
        nonlocal buf_start
        if mode == "topic" and cur_topic is not None:
            flush_blocks(cur_topic["blocks"], buf_start, until)
        elif mode == "sec" and cur_sec is not None:
            flush_blocks(cur_sec["intro"], buf_start, until)
        elif mode == "lead":
            nonlocal lead
            blocks = parse_blocks(tokens, buf_start, until, used_shots, groups)
            parts = []
            for b in blocks:
                if b["type"] == "paragraph":
                    parts.append("".join(s["v"] for s in b["spans"]))
            if parts:
                lead = "\n".join(parts)
        buf_start = until

    while i < len(tokens):
        tok = tokens[i]
        if tok.type == "heading_open" and tok.tag == "h1":
            commit_buffer(i)
            i += 3
            buf_start = i
            continue
        if tok.type == "heading_open" and tok.tag == "h2":
            commit_buffer(i)
            sec_num += 1
            sub_num = 0
            clean, anchor = strip_anchor(tokens[i + 1].content, f"sec-{sec_num}")
            if page == "privacy":
                clean = re.sub(r"^[一二三四五六七八九十]+、", "", clean).strip()
            cur_sec = {"id": anchor, "index": f"{sec_num:02d}", "title": clean, "intro": [], "topics": []}
            sections.append(cur_sec)
            cur_topic = None
            mode = "sec"
            i += 3
            buf_start = i
            continue
        if tok.type == "heading_open" and tok.tag == "h3":
            commit_buffer(i)
            sub_num += 1
            clean, anchor = strip_anchor(tokens[i + 1].content, f"sec-{sec_num}-{sub_num}")
            cur_topic = {"id": anchor, "title": clean, "blocks": []}
            assert cur_sec is not None, f"h3 before h2 in {filename}"
            cur_sec["topics"].append(cur_topic)
            mode = "topic"
            i += 3
            buf_start = i
            continue
        i += 1
    commit_buffer(len(tokens))

    # Drop empty sections and re-index
    non_empty = [s for s in sections if s["intro"] or s["topics"]]
    for idx, s in enumerate(non_empty, 1):
        s["index"] = f"{idx:02d}"

    return {
        "id": page,
        "title": title,
        "lead": lead,
        "layout": "accordion" if page in ("faq", "privacy") else "cards",
        "sections": non_empty,
    }


def validate_html_links(
    target: str,
    html_map: dict[str, str],
    peer_html_map: dict[str, str] | None = None,
    locale: str = "zh",
):
    anchors_by_file: dict[str, set[str]] = {}
    for fname, html in html_map.items():
        anchors_by_file[fname] = set(re.findall(r'\bid="([^"]+)"', html))
    for fname, html in html_map.items():
        for href in re.findall(r'href="([^"]+)"', html):
            if href.startswith(("https://", "http://", "mailto:")):
                continue
            if href.endswith((".webp", ".css")):
                continue
            if href.startswith("#"):
                anchor = href[1:]
                if anchor not in anchors_by_file[fname]:
                    raise ValueError(f"[{target}:{locale}] {fname}: broken anchor #{anchor}")
            elif ".html" in href:
                page_file, _, anchor = href.partition("#")
                if locale == "zh" and page_file.startswith("en/") and peer_html_map is not None:
                    peer_file = page_file[3:]
                    if peer_file not in peer_html_map:
                        raise ValueError(f"[{target}:{locale}] {fname}: broken cross-locale link {href}")
                elif locale == "en" and page_file.startswith("../") and peer_html_map is not None:
                    peer_file = page_file[3:]
                    if peer_file not in peer_html_map:
                        raise ValueError(f"[{target}:{locale}] {fname}: broken cross-locale link {href}")
                else:
                    if page_file not in html_map:
                        raise ValueError(f"[{target}:{locale}] {fname}: broken link {href}")
                    if anchor and anchor not in anchors_by_file[page_file]:
                        raise ValueError(f"[{target}:{locale}] {fname}: broken link anchor {href}")


def validate_android_links(pages: list[dict], locale: str = "zh"):
    anchors_by_file: dict[str, set[str]] = {}
    for p in pages:
        anchors: set[str] = set()
        for s in p["sections"]:
            anchors.add(s["id"])
            for t in s["topics"]:
                anchors.add(t["id"])
        anchors_by_file[f"{p['id']}.html"] = anchors

    def check_spans(page_id: str, spans: list[dict]):
        for sp in spans:
            href = sp.get("href")
            if not href or href.startswith(("https://", "http://")):
                continue
            page_file, _, anchor = href.partition("#")
            if page_file not in anchors_by_file:
                raise ValueError(f"[android:{locale}] {page_id}: broken link {href}")
            if anchor and anchor not in anchors_by_file[page_file]:
                raise ValueError(f"[android:{locale}] {page_id}: broken link anchor {href}")

    def check_blocks(page_id: str, blocks: list[dict]):
        for b in blocks:
            bt = b["type"]
            if bt == "paragraph":
                check_spans(page_id, b["spans"])
            elif bt in ("bullets", "ordered"):
                for item in b["items"]:
                    check_spans(page_id, item)
            elif bt == "note":
                check_blocks(page_id, b["blocks"])
            elif bt == "table":
                for row in b["rows"]:
                    for cell in row:
                        check_spans(page_id, cell)

    for p in pages:
        for s in p["sections"]:
            check_blocks(p["id"], s["intro"])
            for t in s["topics"]:
                check_blocks(p["id"], t["blocks"])


def sync_file(path: Path, content: str, check: bool):
    if check:
        if not path.is_file() or path.read_text(encoding="utf-8") != content:
            raise SystemExit(f"{path.relative_to(ROOT)} is stale. Run python tools/build_manual.py")
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8", newline="\n")


def sync_binary(dst: Path, src: Path, check: bool):
    src_bytes = src.read_bytes()
    if check:
        if not dst.is_file() or dst.read_bytes() != src_bytes:
            raise SystemExit(f"{dst.relative_to(ROOT)} is stale. Run python tools/build_manual.py")
    else:
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)


def prune_dir(directory: Path, expected_names: set[str], check: bool):
    if not directory.is_dir():
        return
    for item in sorted(directory.iterdir()):
        if item.is_file() and item.name not in expected_names:
            if check:
                raise SystemExit(f"Unexpected extra file {item.relative_to(ROOT)}. Run python tools/build_manual.py")
            item.unlink()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()

    # 1. Website (full dual-platform HTML: zh in website/help/, en in website/help/en/)
    web_shots: set[str] = set()
    web_html_zh: dict[str, str] = {}
    web_html_en: dict[str, str] = {}
    for page in LOCALES["zh"]["pages"]:
        web_html_zh[f"{page}.html"] = render_html_page(page, "web", web_shots, locale="zh")
    for page in LOCALES["en"]["pages"]:
        web_html_en[f"{page}.html"] = render_html_page(page, "web", web_shots, locale="en")
    validate_html_links("web", web_html_zh, peer_html_map=web_html_en, locale="zh")
    validate_html_links("web", web_html_en, peer_html_map=web_html_zh, locale="en")
    for fname, html in web_html_zh.items():
        sync_file(WEB_OUT / fname, html, args.check)
    for fname, html in web_html_en.items():
        sync_file(WEB_OUT / "en" / fname, html, args.check)
    prune_dir(WEB_OUT, set(web_html_zh.keys()) | {"manual.css"} | web_shots, args.check)
    prune_dir(WEB_OUT / "en", set(web_html_en.keys()), args.check)

    # 2. Windows desktop bundle (Windows-only HTML + CSS + desktop screenshots)
    win_shots: set[str] = set()
    win_html_zh: dict[str, str] = {}
    win_html_en: dict[str, str] = {}
    for page in CONTENT_PAGES:
        win_html_zh[f"{page}.html"] = render_html_page(page, "windows", win_shots, locale="zh")
        win_html_en[f"{page}.html"] = render_html_page(page, "windows", win_shots, locale="en")
    validate_html_links("windows", win_html_zh, locale="zh")
    validate_html_links("windows", win_html_en, locale="en")
    for fname, html in win_html_zh.items():
        sync_file(DESKTOP_OUT / fname, html, args.check)
    for fname, html in win_html_en.items():
        sync_file(DESKTOP_OUT / "en" / fname, html, args.check)
    sync_file(DESKTOP_OUT / "manual.css", (WEB_OUT / "manual.css").read_text(encoding="utf-8"), args.check)
    for name in sorted(win_shots):
        sync_binary(DESKTOP_OUT / name, WEB_OUT / name, args.check)
    prune_dir(DESKTOP_OUT, set(win_html_zh.keys()) | {"manual.css"} | win_shots, args.check)
    prune_dir(DESKTOP_OUT / "en", set(win_html_en.keys()), args.check)

    # 3. Android bundle (Android-only structured JSON + phone screenshots)
    android_shots: set[str] = set()
    android_pages_zh = [build_android_page(page, android_shots, locale="zh") for page in CONTENT_PAGES]
    android_pages_en = [build_android_page(page, android_shots, locale="en") for page in CONTENT_PAGES]
    validate_android_links(android_pages_zh, locale="zh")
    validate_android_links(android_pages_en, locale="en")
    android_json_zh = json.dumps({"pages": android_pages_zh}, ensure_ascii=False, indent=2) + "\n"
    android_json_en = json.dumps({"pages": android_pages_en}, ensure_ascii=False, indent=2) + "\n"
    sync_file(ANDROID_OUT / "manual.json", android_json_zh, args.check)
    sync_file(ANDROID_OUT / "manual_en.json", android_json_en, args.check)
    for name in sorted(android_shots):
        sync_binary(ANDROID_OUT / name, WEB_OUT / name, args.check)
    prune_dir(ANDROID_OUT, {"manual.json", "manual_en.json"} | android_shots, args.check)

    print(
        f"Manual {'verified' if args.check else 'built'}: "
        f"web={len(web_shots)} shots, windows={len(win_shots)} shots, android={len(android_shots)} shots (zh + en)"
    )


if __name__ == "__main__":
    main()
