"""The release assets, not just Python helpers, must work cold and offline."""
import json
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import bootstrap
from protocol import contains, norm, work_alias


class PackagedCore(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = bootstrap.payload()
        cls.catalog = json.loads(cls.data["bootstrap.json"])

    def entities(self, label, kind):
        return {r["id"] for r in self.catalog["alias"].get(norm(label), []) if r["kind"] == kind}

    def test_exact_reproducible_plain_assets_under_budget(self):
        names = {p.name for p in bootstrap.ASSETS.iterdir()}
        self.assertTrue({"bootstrap.json", "bloom.bin"}.issubset(names))
        self.assertTrue(names.issubset({"bootstrap.json", "bloom.bin", "catalog.db", "catalog_bloom.bin"}))
        self.assertLess(sum(map(len, self.data.values())), 1_000_000)
        self.assertTrue(self.data["bootstrap.json"].startswith(b"{"))
        self.assertTrue(self.data["bloom.bin"].startswith(b"MVB1"))
        for name, data in self.data.items():
            self.assertEqual(data, (bootstrap.ASSETS / name).read_bytes(), name)

    def test_no_false_negatives_or_dangling_references(self):
        self.assertTrue(all(contains(self.data["bloom.bin"], key) for key in self.catalog["alias"]))
        for refs in self.catalog["alias"].values():
            for ref in refs:
                self.assertIn(ref["id"], self.catalog[ref["kind"]])
        for w in self.catalog["work"].values():
            self.assertIn(w["composer_id"], self.catalog["composer"])

    def test_localized_names_and_family_distinctions(self):
        for key, labels in {
            "furtwangler": ["Furtwangler", "福特萬格勒", "富特文格勒"],
            "friedberg": ["Carl Friedberg", "卡尔·弗里德堡", "卡爾·弗里德堡"],
            "lintu": ["Hannu Lintu", "汉努·林图"], "ormandy": ["Eugene Ormandy", "奥曼迪"],
            "cortot": ["科托", "Cortot"], "bavarian-radio-symphony": ["巴伐利亞廣播交響樂團"],
            "lausanne-chamber": ["Lausanne Chamber Orchestra"], "finnish-radio-symphony": ["芬兰广播交响乐团"],
            "munich-philharmonic": ["慕尼黑爱乐"], "rilling": ["Helmuth Rilling"],
            "jochum": ["约胡姆"], "gould": ["顾尔德"], "karajan": ["卡拉揚"],
        }.items():
            for x in labels:
                with self.subTest(key=key, label=x):
                    self.assertIn("local:" + key, self.entities(x, "performer"))
        self.assertEqual(self.entities("J.M.海顿", "composer"), {"local:michael-haydn"})
        self.assertEqual(self.entities("Joseph Haydn", "composer"), {"local:haydn"})
        self.assertNotEqual(self.entities("C. P. E. Bach", "composer"), self.entities("J. S. Bach", "composer"))
        self.assertTrue({"local:karl-richter", "local:richter"}.issubset(self.entities("Richter", "performer")))

    def test_stage_and_solo_strings_are_not_opera_or_keyboards(self):
        for key in ("tchaikovsky-op20", "tchaikovsky-op66", "tchaikovsky-op71", "ravel-bolero"):
            self.assertEqual("ballet", self.catalog["work"]["local:" + key]["genre"])
        for n in (1002, 1004, 1006):
            self.assertEqual("partita", self.catalog["work"][f"local:bach-bwv{n}"]["genre"])

    def test_exact_catalogue_ids_and_set_vs_single(self):
        for comp, cat, work in [
            ("local:bach", "BWV 806", "bach-bwv806"), ("local:bach", "BWV1053", "bach-bwv1053"),
            ("wd:Q255", "Op. 110", "beethoven-op110"), ("wd:Q7294", "op.98", "brahms-op98"),
            ("wd:Q254", "K. 595", "mozart-k595"), ("local:schubert", "D 960", "schubert-d960"),
            ("local:haydn", "Hob. I:104", "haydn-hobi104"), ("local:grieg", "Op.16", "grieg-op16"),
        ]:
            self.assertIn("local:" + work, self.entities(work_alias(comp, cat), "work"))
        self.assertEqual({"local:beethoven-op21"}, self.entities(work_alias("wd:Q255", "Op.21"), "work"))
        self.assertEqual({"local:beethoven-op2sub1"}, self.entities(work_alias("wd:Q255", "Op.2 No.1"), "work"))
        self.assertGreater(len(self.entities(work_alias("wd:Q255", "Op.18"), "work")), 1)
        self.assertEqual([3, 3, 2, 2], [self.catalog["work"][f"local:chopin-op{n}"]["member_count"] for n in (9, 15, 27, 55)])
        self.assertTrue(all(self.catalog["work"][f"local:chopin-op{n}"]["genre"] == "nocturne" for n in (9, 15, 27, 55)))
        self.assertTrue(all(self.catalog["work"][f"local:bach-bwv{n}"]["solo_role"] == "pianist" for n in range(806, 812)))
        self.assertNotIn("solo_role", self.catalog["work"]["local:bach-bwv1053"])
        self.assertIn("local:chopin-ballades", self.entities("四首叙事曲", "work"))
        self.assertNotIn("local:chopin-op52", self.entities("四首叙事曲", "work"))
        self.assertGreater(len(self.entities("Symphony No. 3", "work")), 3)
        self.assertNotIn("local:haydn-hobxx2", self.entities("临终七言", "work"))
