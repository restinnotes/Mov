"""Turn an existing Mov. AI review export into a local, demo-only replay fixture.

The output still contains listening preferences. Keep it out of version control.
Use only reviewed source titles and credits. Descriptions, raw artist credits,
record IDs, local paths and URLs are not required for replay.
"""
import argparse
import json
import re
from pathlib import Path


PRIVATE = re.compile(
    r"(?:https?|file|content)://\S+|[a-z]:[\\/]\S+|\\\\\S+|"
    r"(?:/storage|/data|/Users|/home|/sdcard)/\S+|\S+@\S+|BV\w{10}|(?<!\d)\d{8,}(?!\d)",
    re.IGNORECASE,
)


def clean(text: str) -> str:
    if not isinstance(text, str):
        raise ValueError("Expected a text field in the review export")
    return PRIVATE.sub("…", text).strip()


def review_seed(lines):
    group, rows = 0, []
    for line in lines:
        if not line.startswith(("{", "[")):
            continue
        row = json.loads(line)
        if isinstance(row, dict):
            if "title" in row:
                group += 1
                title = clean(row["title"])
            continue
        if not group or len(row) != 8 or row[0] != len(rows) + 1:
            raise ValueError("Expected a complete Mov. review export, in its original order")
        _, part, name, performers, composers, works, kind, _ = row
        if part is not None and type(part) is not int:
            raise ValueError("Invalid part number")
        if kind not in ("PERFORMANCE", "LECTURE", "NON_CLASSICAL", "UNKNOWN"):
            raise ValueError("Unexpected classification")
        credits = []
        for names in (performers, composers, works):
            if not isinstance(names, list):
                raise ValueError("Expected a list of names")
            credits.append([clean(value) for value in names])
        rows.append([group, part, clean(name), *credits, kind, title])
    if not rows:
        raise ValueError("No listening records in this file")
    return rows


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("export", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    dest = root / ".tmp" / "review-seed.json"
    with args.export.open(encoding="utf-8-sig") as stream:
        rows = review_seed(stream)
    dest.parent.mkdir(exist_ok=True)
    dest.write_text(json.dumps(rows, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(rows)} recordings saved to {dest}")
