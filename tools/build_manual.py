"""Run python tools/build_manual.py [--check] after editing docs/MOV_*.md.
Requires markdown-it-py 4.2.0. Commit the generated pages for all three clients.
"""
import argparse
import re
from html import escape
from pathlib import Path

from markdown_it import MarkdownIt

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "website/help"
PAGES = {"features": ("MOV_FEATURES.md", "功能一览"),
         "guide": ("MOV_GUIDE.md", "使用指南"),
         "privacy": ("MOV_DISCLOSURE.md", "隐私与联网")}
md = MarkdownIt("commonmark", {"html": False}).enable("table")


def gallery(match):
    shots = re.findall(r'!\[(.+?)\]\(\.\./website/help/([a-z]+\.webp)\)', match[0])
    figures = []
    for caption, name in shots:
        if not (OUT / name).is_file():
            raise FileNotFoundError(name)
        shot = Path(name).stem
        phone = shot in ('parts', 'selected', 'player', 'timer', 'albums', 'tracks')
        if phone:
            size = 'width="640" height="1266"'
        elif shot == 'selection':
            size = 'width="1344" height="842"'
        else:
            size = 'width="1440" height="902"'
        classes = f'shot-{shot}' + (' phone' if phone else '')
        figures.append(f'<figure class="{classes}"><a href="{name}" aria-label="放大图片：{escape(caption)}">'
                       f'<img {size} loading="lazy" src="{name}" alt="{escape(caption)}"></a>'
                       f'<figcaption>{escape(caption)}</figcaption></figure>')
    return '<div class="manual-shots">' + ''.join(figures) + '</div>'


def topics(page, body):
    # Fold the existing Markdown sections. Privacy disclosures remain available in full.
    chunks = re.split(r'<h2 id="([^"]+)">(.+?)</h2>', body)
    intro = chunks[0].split('</h1>', 1)[-1].replace('<hr />', '').strip()
    names = {
        'guide': '使用指南', 'features': '想了解什么？', 'privacy': '隐私与联网',
    }
    rows = []
    for anchor, heading, text in zip(chunks[1::3], chunks[2::3], chunks[3::3]):
        heading = re.sub(r'^[一二三四五六七八九十]+、', '', heading)
        text = text.replace('<hr />', '')
        if page == 'privacy' and not rows:
            text = intro + text
        pieces = re.split(r'<h3>(.+?)</h3>', text)
        answer = pieces[0] + ''.join(
            f'<details class="answer"><summary>{title}</summary>{detail}</details>'
            for title, detail in zip(pieces[1::2], pieces[2::2])
        )
        opened = ' open' if page == 'guide' and not rows else ''
        rows.append(f'<details class="topic" id="{anchor}"{opened}><summary>{heading}</summary>'
                    f'<div class="body">{answer}</div></details>')
    top = {'guide': '<span class="photo-hint">点图查看原图</span>',
           'features': '<p><a href="guide.html">查看实机图解</a></p>',
           'privacy': '<p>关闭云同步时，歌单和统计保存在本机。在线播放会连接对应平台。</p>'}[page]
    title = f'<h1>{names[page]}</h1>'
    intro = f'<header>{title}{top}</header>' if page == 'guide' else title + top
    return intro + ''.join(rows)


def render(page):
    filename, title = PAGES[page]
    source = (ROOT / 'docs' / filename).read_text(encoding='utf-8')
    # Chinese quotation marks next to Han characters confuse CommonMark emphasis.
    source = re.sub(r'\*\*(「[^*\n]+」)\*\*', r' **\1** ', source)
    for key, (file, _) in PAGES.items():
        source = source.replace(f']({file})', f']({key}.html)')
    groups = []
    def collect(match):
        groups.append(gallery(match))
        return f'MANUALSHOT{len(groups)}\n'
    source = re.sub(r'(?:^!\[.+?\]\(\.\./website/help/[a-z]+\.webp\)\n)+', collect, source, flags=re.M)
    tokens = md.parse(source)
    section = 0
    headers = []
    for i, token in enumerate(tokens):
        if token.type == 'table_open':
            headers = []
        elif token.type == 'th_open':
            headers.append(tokens[i+1].content)
        elif token.type == 'tr_open':
            column = 0
        elif token.type == 'td_open':
            token.attrSet('data-label', headers[column])
            column += 1
        if token.type == 'heading_open' and token.tag == 'h2':
            section += 1
            anchor = f'{page}-{section}'
            token.attrSet('id', anchor)
    body = md.renderer.render(tokens, md.options, {}).replace('&lt;br&gt;', '<br>')
    for i, group in enumerate(groups, 1):
        body = body.replace(f'<p>MANUALSHOT{i}</p>', group)
    if 'MANUALSHOT' in body or '../website/' in body or '.md"' in body or '**' in body:
        raise ValueError(f'Check links and screenshot paragraphs in {filename}')
    body = topics(page, body)
    links = []
    for key in ("guide", "features", "privacy"):
        label = PAGES[key][1]
        current = ' aria-current="page"' if key == page else ''
        links.append(f'<a href="{key}.html"{current}>{label}</a>')
    return f'''<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="theme-color" content="#faf5e8">
<title>{title}｜Mov.</title>
<link rel="stylesheet" href="manual.css">
</head>
<body class="manual-page">
<main class="mov-manual" id="manual-top">
<nav aria-label="帮助文档"><a class="manual-brand" href="https://mov-download.pages.dev/" aria-label="Mov. 官网">Mov.</a>{''.join(links)}</nav>
<div class="manual-layout">
<article>
{body}
<footer><a href="#manual-top">回到顶部 ↑</a></footer>
</article>
</div>
</main>
</body>
</html>
'''


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    for page in PAGES:
        path = OUT / f'{page}.html'
        html = render(page)
        if args.check:
            if path.read_text(encoding='utf-8') != html:
                raise SystemExit(f'{path.name} is stale. Run python tools/build_manual.py')
        else:
            path.write_text(html, encoding='utf-8', newline='\n')

