#!/usr/bin/env python3
"""Optional, explicitly invoked developer-side public dataset collection. The Android app never runs this."""

import argparse
from contextlib import closing
import email.utils
import json
import os
import re
import sqlite3
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from protocol import canonical
from sources import OPENOPUS_URL

UUID = re.compile(r"[\da-fA-F]{8}-(?:[\da-fA-F]{4}-){3}[\da-fA-F]{12}\Z")
AGENT = "MovClassicalCatalog/1.0 (+https://github.com/restinnotes/Mov)"


class PublicJSON:
    def __init__(self, interval=1.1):
        self.last = 0
        self.interval = interval

    def __call__(self, url):
        for attempt in range(5):
            time.sleep(max(0, self.interval - (time.monotonic() - self.last)))
            self.last = time.monotonic()
            try:
                req = urllib.request.Request(
                    url, headers={"User-Agent": AGENT, "Accept": "application/json"}
                )
                with urllib.request.urlopen(req, timeout=45) as r:
                    return json.load(r)
            except urllib.error.HTTPError as e:
                if e.code not in (429, 502, 503, 504) or attempt == 4:
                    raise
                delay = e.headers.get("Retry-After", "")
                if delay.isdigit():
                    pause = int(delay)
                else:
                    try:
                        pause = max(
                            0, email.utils.parsedate_to_datetime(delay).timestamp() - time.time()
                        )
                    except (ValueError, TypeError):
                        pause = 0
                if pause > 300:
                    raise RuntimeError(f"server requested {pause:.0f}s wait; rerun later") from e
                time.sleep(max(2**attempt, pause))
            except (TimeoutError, urllib.error.URLError):
                if attempt == 4:
                    raise
                time.sleep(2**attempt)


def write_atomic(path, data):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_name(path.name + ".partial")
    temp.write_bytes(data)
    os.replace(temp, path)


def mburl(entity, id="", **qs):
    return (
        "https://musicbrainz.org/ws/2/"
        + entity
        + ("/" + id if id else "")
        + "?"
        + urllib.parse.urlencode({**qs, "fmt": "json"})
    )


def collect_mb(out, artists, recording_ids, read, releases=()):
    """Persist discoveries/checkpoints after each successful record. Never loop on an empty page."""
    out.mkdir(parents=True, exist_ok=True)
    with closing(sqlite3.connect(out / "collection.sqlite")) as db:
        db.executescript("""
        CREATE TABLE IF NOT EXISTS artist(id TEXT PRIMARY KEY,offset INTEGER NOT NULL DEFAULT 0,done INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS recording(id TEXT PRIMARY KEY,raw BLOB);
        CREATE TABLE IF NOT EXISTS work(id TEXT PRIMARY KEY,raw BLOB);
        CREATE TABLE IF NOT EXISTS release_input(id TEXT PRIMARY KEY,done INTEGER NOT NULL DEFAULT 0);
        """)
        for table, ids in [
            ("artist", artists),
            ("recording", recording_ids),
            ("release_input", releases),
        ]:
            for key in ids:
                if not UUID.fullmatch(key):
                    raise ValueError("not a public MusicBrainz ID: " + key)
                db.execute("insert or ignore into " + table + "(id) values (?)", (key.lower(),))
        db.commit()
        while row := db.execute(
            "select id from release_input where done=0 order by id limit 1"
        ).fetchone():
            key = row[0]
            release = read(mburl("release", key, inc="recordings"))
            if release.get("id") != key:
                raise ValueError("unexpected release returned")
            for medium in release["media"]:
                for track in medium.get("tracks", []):
                    rid = track.get("recording", {}).get("id")
                    if rid:
                        db.execute("insert or ignore into recording(id) values (?)", (rid,))
            db.execute("update release_input set done=1 where id=?", (key,))
            db.commit()
        while row := db.execute(
            "select id,offset from artist where done=0 order by id limit 1"
        ).fetchone():
            aid, offset = row
            doc = read(mburl("recording", artist=aid, limit=100, offset=offset))
            page = doc["recordings"]
            count = int(doc["recording-count"])
            if not page and offset < count:
                raise ValueError("empty MB page before declared total")
            for r in page:
                db.execute("insert or ignore into recording(id) values (?)", (r["id"],))
            nxt = offset + len(page)
            db.execute("update artist set offset=?,done=? where id=?", (nxt, nxt >= count, aid))
            db.commit()
        while row := db.execute(
            "select id from recording where raw is null order by id limit 1"
        ).fetchone():
            key = row[0]
            r = read(mburl("recording", key, inc="artist-credits+artist-rels+work-rels"))
            if r.get("id") != key:
                raise ValueError("unexpected recording returned, do not save it")
            for rel in r.get("relations", []):
                w = rel.get("work", {})
                if rel.get("type") == "performance" and w.get("id"):
                    db.execute("insert or ignore into work(id) values (?)", (w["id"],))
            db.execute("update recording set raw=? where id=?", (canonical(r), key))
            db.commit()
        while row := db.execute("select id from work where raw is null order by id limit 1").fetchone():
            key = row[0]
            w = read(mburl("work", key, inc="artist-rels+work-rels+aliases"))
            if w.get("id") != key:
                raise ValueError("unexpected work returned, do not save it")
            db.execute("update work set raw=? where id=?", (canonical(w), key))
            db.commit()
        for table in ("recording", "work"):
            temp = out / (table + ".ndjson.partial")
            with temp.open("wb") as f:
                for (raw,) in db.execute("select raw from " + table + " order by id"):
                    f.write(raw + b"\n")
            os.replace(temp, out / (table + ".ndjson"))
        return {
            table: db.execute("select count(*) from " + table).fetchone()[0]
            for table in ("artist", "recording", "work")
        }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="action", required=True)
    oo = sub.add_parser("openopus")
    oo.add_argument("--out", type=Path, default=Path("downloads/openopus.json"))
    wd = sub.add_parser(
        "wikidata-items",
        help="targeted public input for smoke tests; full occupation closure uses the bulk dump",
    )
    wd.add_argument("qids", nargs="+")
    wd.add_argument("--out", type=Path, default=Path("downloads/wd.ndjson"))
    mb = sub.add_parser("musicbrainz")
    mb.add_argument("--artist", action="append", default=[])
    mb.add_argument("--recording", action="append", default=[])
    mb.add_argument(
        "--release",
        action="append",
        default=[],
        help="expand from the actual published disc and all its tracks",
    )
    mb.add_argument("--releases-file", type=Path)
    mb.add_argument(
        "--artists-file", type=Path, help="public MBIDs, one per line, without a count limit"
    )
    mb.add_argument("--out", type=Path, default=Path("downloads/mb"))
    a = p.parse_args()
    read = PublicJSON()
    if a.action == "openopus":
        write_atomic(a.out, canonical(read(OPENOPUS_URL)))
    elif a.action == "wikidata-items":
        data = []
        for key in a.qids:
            if not re.fullmatch("Q[1-9][0-9]*", key):
                p.error("expected a Wikidata QID")
            d = read("https://www.wikidata.org/wiki/Special:EntityData/" + key + ".json")
            data.append(canonical(d["entities"][key]))
        write_atomic(a.out, b"\n".join(data) + b"\n")
    else:
        artists = a.artist + (a.artists_file.read_text(encoding="utf-8").splitlines() if a.artists_file else [])
        releases = a.release + (a.releases_file.read_text(encoding="utf-8").splitlines() if a.releases_file else [])
        if not artists and not a.recording and not releases:
            p.error("provide public release, recording or artist MBIDs")
        print(json.dumps(collect_mb(a.out, artists, a.recording, read, releases)))


if __name__ == "__main__":
    main()
