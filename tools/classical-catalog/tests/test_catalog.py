import bz2
import gzip
import io
import json
import sqlite3
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import benchmark
import catalog
import protocol as p
import seed
import sources


def wd_prop(*values):
    return [{"mainsnak": {"datavalue": {"value": v}}} for v in values]


class Wire(unittest.TestCase):
    def test_golden_hash_and_unicode(self):
        for v in json.loads((ROOT / "data/protocol-vectors.json").read_text(encoding="utf-8")):
            k = p.norm(v["raw"])
            self.assertEqual(v["key"], k)
            self.assertEqual(v["alias_shard"], p.bucket("alias", k))
            self.assertEqual(v["work_shard"], p.bucket("work", k))
            self.assertEqual(v["bits_at_m1024_k7"], p.probes(k, 1024, 7))

    def test_bloom_signs_and_malformed(self):
        keys = ["a", "wdq255op111", "卡门主题变奏曲", "marthaargerich", "z"]
        blob = p.bloom(keys)
        self.assertEqual(b"MVB1", blob[:4])
        self.assertTrue(all(p.contains(blob, k) for k in keys))
        self.assertEqual(blob, p.bloom(keys[::-1]))
        for bad in [blob[1:], blob[:-1], blob[:8] + b"\0\0\0\0" + blob[12:]]:
            with self.assertRaises(ValueError):
                p.contains(bad, "z")
        self.assertEqual(p.work_alias("wd:Q255", "Op. 111"), "wdq255op111")

    def test_mismatching_ids_do_not_merge_by_name(self):
        with sqlite3.connect(":memory:") as conn:
            db = catalog.Catalog(conn)
            for i in (1, 2):
                db.put(dict(kind="performer", id=f"mb:{i}", name="Same Name", roles=["PIANIST"]))
            db.create_aliases()
            res = db.shard("alias", p.bucket("alias", "samename"))
            self.assertEqual({"mb:1", "mb:2"}, {c["id"] for c in res["samename"]})

    def test_same_person_may_have_two_roles(self):
        with sqlite3.connect(":memory:") as conn:
            db = catalog.Catalog(conn)
            for r in seed.rows():
                db.put(r)
            db.create_aliases()
            hits = db.shard("alias", p.bucket("alias", "schnabel"))["schnabel"]
            self.assertEqual(
                {("composer", "local:schnabel"), ("performer", "local:schnabel")},
                {(r["kind"], r["id"]) for r in hits},
            )

    def test_real_distractors_and_spelling_variants(self):
        with sqlite3.connect(":memory:") as conn:
            db = catalog.Catalog(conn)
            for r in seed.rows():
                db.put(r)
            db.create_aliases()

            def ids(s):
                k = p.norm(s)
                return {c["id"] for c in db.shard("alias", p.bucket("alias", k))[k]}

            for short, long in [
                ("塞尔", "汉斯·施密特-伊塞尔施泰特"),
                ("泰特", "漢斯·施密特-伊塞爾施泰特"),
                ("特纳", "魏因加特纳"),
                ("洛维", "霍洛维茨"),
            ]:
                self.assertTrue(ids(short).isdisjoint(ids(long)))
            self.assertEqual(ids("瑪莎·阿格麗希"), ids("Martha Argerich"))
            self.assertEqual(ids("瑪塔·阿格里奇"), ids("Martha Argerich"))
            self.assertEqual(ids("祈马罗萨"), ids("奇马罗萨"))
            self.assertEqual(3, len(ids("鲁宾斯坦")))
            for raw in (
                "Artur Bodanzky",
                "Ferdinand Grossmann",
                "Siegmund von Hausegger",
                "Ignaz Friedman",
                "Mieczysław Horszowski",
                "Willem Mengelberg",
                "Bronisław Huberman",
                "Jeanne Bovet",
            ):
                self.assertTrue(ids(raw))

    def test_conflicting_external_identifiers_blocked(self):
        with sqlite3.connect(":memory:") as conn:
            db = catalog.Catalog(conn)
            db.link("mb:a", "wd:1")
            with self.assertRaises(ValueError):
                db.link("mb:a", "wd:2")
            with self.assertRaises(ValueError):
                db.link("wd:1", "mb:a")

    def test_disputed_public_identifier_is_preserved_as_unresolved(self):
        with sqlite3.connect(":memory:") as conn:
            db = catalog.Catalog(conn)
            db.link("mb:both", "wd:1", reviewed=False)
            db.link("mb:both", "wd:2", reviewed=False)
            self.assertEqual("mb:both", db.canon("mb:both"))
            db.link("mb:both", "wd:3", reviewed=False)
            self.assertEqual("mb:both", db.canon("mb:both"))
            db.link("mb:reviewed", "wd:Z")
            db.link("mb:reviewed", "wd:conflict", reviewed=False)
            self.assertEqual("wd:Z", db.canon("mb:reviewed"))


class Inputs(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.d = Path(self.tmp.name)

    def ndjson(self, name, rows):
        path = self.d / name
        path.write_text("".join(json.dumps(r, ensure_ascii=False) + "\n" for r in rows), encoding="utf-8")
        return path

    def test_openopus_missing_ids_duplicate_titles(self):
        path = self.d / "dump.json"
        person = dict(
            name="Composer",
            complete_name="B Composer",
            works=[
                {"title": "Miniature", "genre": "Piano"},
                {"title": "Miniature", "genre": "Piano"},
                {"title": "Study op. 10", "genre": "Piano"},
            ],
        )
        path.write_text(json.dumps({"composers": [person]}), encoding="utf-8")
        a = list(sources.openopus(path))
        b = list(sources.openopus(path))
        self.assertEqual(a, b)
        self.assertEqual(3, len({i["id"] for i in a if i["kind"] == "work"}))
        self.assertEqual("op. 10", a[-1]["catalog"])

    def test_full_wikidata_nested_subclass_no_chinese_requirements(self):
        rows = [
            {"id": "Q997", "claims": {"P279": wd_prop({"id": "Q61996187"})}},
            {"id": "Q998", "claims": {"P279": wd_prop({"id": "Q997"})}},
            {
                "id": "Q1",
                "labels": {"pl": {"value": "Pianista"}},
                "aliases": {},
                "claims": {
                    "P106": wd_prop({"id": "Q998"}, {"id": "Q36834"}),
                    "P434": wd_prop("a-test-mbid"),
                    "P569": wd_prop({"time": "+1877-01-01T00:00:00Z", "precision": 9}),
                    "P570": wd_prop({"time": "+1900-00-00T00:00:00Z", "precision": 7}),
                },
            },
            {"id": "Q2", "labels": {"en": {"value": "Other person"}}, "claims": {}},
        ]
        path = self.d / "wd.json.bz2"
        path.write_bytes(
            bz2.compress(("[\n" + ",\n".join(json.dumps(r) for r in rows) + "\n]\n").encode())
        )
        with sqlite3.connect(":memory:") as db:
            out = list(sources.wikidata(path, db))
        self.assertEqual(
            {("composer", "Pianista"), ("performer", "Pianista")}, {(r["kind"], r["name"]) for r in out}
        )
        self.assertEqual(1877, out[0]["birth"])
        self.assertIsNone(out[0]["death"])
        self.assertEqual(["mb:a-test-mbid"], out[0]["same_as"])

    def test_musicbrainz_recording_credits_are_not_automatic_performers(self):
        record = dict(
            id="rec",
            title="Concerto",
            **{
                "first-release-date": "2016-02-02",
                "artist-credit": [
                    {"name": "Composer", "artist": {"id": "c", "name": "Composer"}},
                    {"artist": {"id": "cold", "name": "Cold Name"}},
                ],
            },
            relations=[
                {
                    "type": "performance",
                    "begin": "1938",
                    "end": "1938",
                    "work": {"id": "w", "title": "Work", "type": "Concerto"},
                },
                {
                    "type": "instrument",
                    "attributes": ["piano"],
                    "artist": {"id": "p", "name": "Pianist"},
                },
                {"type": "arranger", "artist": {"id": "a", "name": "Arranger"}},
            ],
        )
        rpath = self.ndjson(
            "recordings.ndjson", [record, dict(id="non", title="podcast", relations=[])]
        )
        out = list(sources.mbrecordings(rpath))
        r = next(x for x in out if x["kind"] == "recording")
        self.assertEqual(["mb:p"], r["performer_ids"])
        self.assertIsNone(r["orchestra_id"])
        self.assertEqual(1938, r["year"])
        self.assertEqual({"mb:c", "mb:cold"}, {x["id"] for x in out if x.get("credit_only")})
        self.assertNotIn("mb:a", [x["id"] for x in out])
        del record["relations"][0]["begin"]
        del record["relations"][0]["end"]
        rpath = self.ndjson("reissue.ndjson", [record])
        self.assertIsNone(
            next(x for x in sources.mbrecordings(rpath) if x["kind"] == "recording")["year"]
        )
        self.assertEqual([], list(sources.mbrecordings(rpath, lambda w: False)))

    def test_work_composer_and_credited_arranger_separation(self):
        path = self.ndjson(
            "work.ndjson",
            [
                dict(
                    id="w",
                    title="Op. 111",
                    relations=[
                        {"type": "composer", "artist": {"id": "c", "name": "Composer"}},
                        {"type": "arranger", "artist": {"id": "a", "name": "Arranger"}},
                    ],
                )
            ],
        )
        rows = list(sources.mbworks(path))
        self.assertEqual(["mb:c", "mb:w"], [r["id"] for r in rows])
        self.assertEqual("mb:c", rows[-1]["composer_id"])
        self.assertEqual([], list(sources.mbworks(path, lambda w: False)))

    def test_official_mb_tar_is_stream_read_not_extracted(self):
        path = self.d / "snap.tar.xz"
        with tarfile.open(path, "w:xz") as t:
            for name, data in [("README", b"hi"), ("mbdump/recording", b'{"id":"a"}\n')]:
                i = tarfile.TarInfo(name)
                i.size = len(data)
                t.addfile(i, io.BytesIO(data))
        self.assertEqual([{"id": "a"}], list(sources.objects(path)))


class EntryPoints(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.out = Path(self.tmp.name) / "site"

    def build(self, *args):
        return subprocess.run(
            [sys.executable, "catalog.py", "build", "--out", str(self.out), *args],
            cwd=ROOT,
            check=True,
            capture_output=True,
        )

    def test_cli_exports_complete_integrity_checked_tree_and_rebuilds_identically(self):
        self.build()
        raw = (self.out / "v1/manifest.json").read_bytes()
        m = json.loads(raw)
        self.assertEqual(m["counts"]["recording"], 3)
        self.assertEqual(1090, len(m["files"]))
        self.assertTrue((self.out / "index.html").is_file())
        report = json.loads(
            subprocess.check_output(
                [sys.executable, "catalog.py", "verify", "--strict", "--out", str(self.out)], cwd=ROOT
            )
        )
        self.assertEqual(0, report["false_negatives"])
        self.assertLess(report["core_compressed_bytes"], 1_000_000)
        self.assertTrue(report["holdout_gate"])
        self.build()
        self.assertEqual(raw, (self.out / "v1/manifest.json").read_bytes())
        (self.out / "v1/core/bloom.bin.gz").write_bytes(b"bad")
        with self.assertRaisesRegex(ValueError, "checksum mismatch"):
            catalog.inspect_site(self.out)

    def test_published_sources_real_recording_and_split_movements(self):
        self.build()

        def lookup(fam, k):
            file = self.out / "v1/shards" / fam / (p.bucket(fam, k) + ".json.gz")
            return json.loads(gzip.decompress(file.read_bytes()))[k]

        fr = lookup("recording", "local:brahms-op83")[0]
        self.assertEqual("1951-11-02", fr["date_begin"])
        self.assertEqual(["CF#001"], fr["reference_codes"])
        self.assertIn("local:stresemann", fr["performer_ids"])
        w = lookup("work", "local:beethoven-op111")
        self.assertEqual(2, len(w["parts"]))
        self.assertTrue(all(len(lookup("recording", k)) == 1 for k in w["parts"]))
        self.assertNotEqual(
            lookup("recording", w["parts"][0])[0]["id"], lookup("recording", w["parts"][1])[0]["id"]
        )

    def test_reference_benchmark_cannot_pass_by_omitting_unknowns(self):
        suite = {
            "cases": [
                {"id": "one", "expect": {"recording_year": None}, "never": {"performer_ids": ["UP"]}},
                {"id": "two", "expect": {"performer_ids": ["A"]}},
            ],
            "cluster_comparisons": [{"ids": ["one", "two"], "same": False}],
        }
        with self.subTest("missing"):
            self.assertFalse(benchmark.evaluate(suite, [])["passed"])
        a = [
            dict(id="one", recording_year=None, performer_ids=[], cluster_id="x"),
            dict(id="two", performer_ids=["A"], cluster_id="y"),
        ]
        self.assertTrue(benchmark.evaluate(suite, a)["passed"])
        for bad in [
            a + a[:1],
            [{**a[0], "performer_ids": ["UP"]}, a[1]],
            [a[0], {**a[1], "cluster_id": "x"}],
        ]:
            self.assertFalse(benchmark.evaluate(suite, bad)["passed"])
        no_predictions = subprocess.run([sys.executable, "benchmark.py"], cwd=ROOT, capture_output=True)
        self.assertNotEqual(0, no_predictions.returncode)

    def test_gold_cases_each_have_checkable_assertion(self):
        suite = json.loads((ROOT / "data/recognition-cases.json").read_text(encoding="utf-8"))
        self.assertEqual(len(suite["cases"]), len({c["id"] for c in suite["cases"]}))
        self.assertTrue(all(c.get("expect") or c.get("never") for c in suite["cases"]))
        inputs = (
            subprocess.check_output([sys.executable, "benchmark.py", "--inputs"], cwd=ROOT)
            .decode()
            .splitlines()
        )
        self.assertEqual(len(suite["cases"]), len(inputs))
        self.assertNotIn("expect", json.loads(inputs[0]))
