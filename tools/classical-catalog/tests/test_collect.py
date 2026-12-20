import json
import sys
import tempfile
import unittest
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from collect import collect_mb


class Collect(unittest.TestCase):
    def test_expand_paginate_resume_deduplicate(self):
        artist = "00000000-0000-0000-0000-000000000001"
        rs = ["00000000-0000-0000-0000-00000000000" + i for i in ["2", "3"]]
        w = "00000000-0000-0000-0000-000000000004"
        seen = []
        once = {rs[-1]}

        def read(url):
            p = urlsplit(url)
            q = parse_qs(p.query)
            seen.append((p.path, q))
            if p.path.endswith("/recording"):
                offset = int(q["offset"][0])
                return {"recording-count": 2, "recordings": [{"id": rs[offset]}]}
            if p.path.endswith("/work/" + w):
                return {"id": w, "title": "Work"}
            rid = p.path.split("/")[-1]
            if rid in once:
                once.remove(rid)
                raise ConnectionError("simulated server interruption")
            return {
                "id": rid,
                "title": "Historical",
                "relations": [{"type": "performance", "work": {"id": w}}],
            }

        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            with self.assertRaises(ConnectionError):
                collect_mb(d, [artist], [rs[0]], read)
            self.assertFalse((d / "recording.ndjson").exists())
            self.assertEqual(
                {"artist": 1, "recording": 2, "work": 1}, collect_mb(d, [artist], [], read)
            )
            self.assertEqual(
                rs, [json.loads(row)["id"] for row in (d / "recording.ndjson").read_text(encoding="utf-8").splitlines()]
            )
            call_count = len(seen)
            self.assertEqual(
                {"artist": 1, "recording": 2, "work": 1}, collect_mb(d, [artist], [], read)
            )
            self.assertEqual(call_count, len(seen))
            self.assertEqual(1, sum(x[0].endswith("/" + rs[0]) for x in seen))

    def test_rejects_non_public_id_as_input(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(ValueError):
                collect_mb(Path(d), ["https://anything"], [], None)

    def test_disc_drives_expansion_even_if_credited_to_composer(self):
        release = "00000000-0000-0000-0000-000000000005"
        rec = "00000000-0000-0000-0000-000000000006"

        def read(url):
            if "/release/" in url:
                return {
                    "id": release,
                    "media": [{"tracks": [{"recording": {"id": rec}}, {"recording": {"id": rec}}]}],
                }
            return {"id": rec, "title": "archival recording", "relations": []}

        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(
                {"artist": 0, "recording": 1, "work": 0}, collect_mb(Path(d), [], [], read, [release])
            )
