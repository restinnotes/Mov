#!/usr/bin/env python3
"""Build the v1 catalog. Offline, stdlib only, no changes to the Android database."""

import argparse
from contextlib import closing
import gzip
import hashlib
import json
import shutil
import sqlite3
import statistics
import tempfile
from collections import defaultdict
from pathlib import Path

import seed
import sources
from protocol import HERE, FOLD, bucket, canonical, contains, gzip_stable, norm, work_alias

FAMILIES = {"alias": 256, "performer": 256, "work": 64, "recording": 256, "composer": 256}
KIND = ("composer", "performer", "work", "recording")


def batched(query):
    while rows := query.fetchmany(1024):
        yield from rows


class Catalog:
    """Import records on disk; export one JSON shard at a time. Inputs are explicit, ordered snapshots."""

    def __init__(self, db):
        self.db = db
        db.executescript("""
        CREATE TABLE rows(kind TEXT,k TEXT,k2 TEXT,data BLOB,shard TEXT,
            PRIMARY KEY(kind,k,k2)) WITHOUT ROWID;
        CREATE INDEX rowshards ON rows(kind,shard);
        CREATE TABLE refs(a TEXT, kind TEXT,id TEXT,shard TEXT,PRIMARY KEY(a,kind,id)) WITHOUT ROWID;
        CREATE INDEX refshards ON refs(shard);
        CREATE TABLE redirect(src TEXT PRIMARY KEY,dst TEXT) WITHOUT ROWID;
        CREATE TABLE reviewed(src TEXT PRIMARY KEY) WITHOUT ROWID;
        CREATE TABLE disputed(src TEXT PRIMARY KEY) WITHOUT ROWID;
        """)
        self.seed_composers = set()

    def canon(self, key):
        if not key:
            return key
        seen = set()
        while key not in seen:
            seen.add(key)
            r = self.db.execute("select dst from redirect where src=?", (key,)).fetchone()
            if not r:
                return key
            key = r[0]
        raise ValueError("cyclic catalog identity mapping: " + str(key))

    def link(self, src, dst, reviewed=True):
        if src == dst:
            return
        if not reviewed and self.db.execute("SELECT 1 FROM disputed WHERE src=?", (src,)).fetchone():
            return
        if self.canon(src) != src and self.canon(src) != self.canon(dst):
            if reviewed:
                raise ValueError(f"conflicting explicit identifier links for {src}")
            # Conflicting P434 claims in a crowd-sourced dump cannot safely link two people.
            self.db.execute("INSERT OR IGNORE INTO disputed VALUES (?)", (src,))
            if not self.db.execute("SELECT 1 FROM reviewed WHERE src=?", (src,)).fetchone():
                self.db.execute("DELETE FROM redirect WHERE src=?", (src,))
            return
        if self.canon(dst) == src:
            raise ValueError("cyclic redirect")
        self.db.execute("insert or replace into redirect values (?,?)", (src, self.canon(dst)))
        if reviewed:
            self.db.execute("INSERT OR IGNORE INTO reviewed VALUES (?)", (src,))

    def put(self, r):
        r = r.copy()
        kind = r.pop("kind")
        key = self.canon(r["id"])
        r["id"] = key
        if kind not in KIND:
            raise ValueError("unknown entity " + kind)
        for alias in r.pop("same_as", []):
            self.link(alias, key, reviewed=False)
        for name in ("composer_id", "work_id", "parent_work_id", "orchestra_id"):
            if name in r:
                r[name] = self.canon(r[name])
        for name in ("performer_ids", "composer_ids"):
            if name in r:
                r[name] = sorted({self.canon(i) for i in r[name]})
        if "artist_credits" in r:
            r["artist_credits"] = [dict(c, id=self.canon(c.get("id"))) for c in r["artist_credits"]]
        k2 = r.get("work_id", "") if kind == "recording" else ""
        old = self.db.execute(
            "select data from rows where kind=? and k=? and k2=?", (kind, key, k2)
        ).fetchone()
        if old:
            prior = json.loads(old[0])
            merged = {**r, **prior}
            for field in r.keys() | prior.keys():
                x, y = prior.get(field), r.get(field)
                if field in (
                    "aliases",
                    "provenance",
                    "roles",
                    "catalogs",
                    "composer_ids",
                    "performer_ids",
                ):
                    merged[field] = sorted(set(x or []) | set(y or []))
                elif field == "credit_only":
                    merged[field] = bool(x and y)
                elif x is None or x == "":
                    merged[field] = y
            if r.get("name") != prior.get("name") and r.get("name"):
                merged["aliases"] = sorted(set(merged.get("aliases") or []) | {r["name"]})
            r = merged
        sh = bucket(kind, k2 or key)
        self.db.execute(
            "insert or replace into rows values (?,?,?,?,?)", (kind, key, k2, canonical(r), sh)
        )

    def create_aliases(self):
        self.db.execute("delete from refs")
        for kind, ident, raw in batched(
            self.db.execute("select kind,k,data from rows where kind != 'recording'")
        ):
            r = json.loads(raw)
            aliases = {norm(a) for a in [r["name"], *(r.get("aliases") or [])] if a}
            if kind == "work" and r.get("composer_id"):
                for cat in [r.get("catalog"), *(r.get("catalogs") or [])]:
                    if cat:
                        aliases.add(work_alias(r["composer_id"], cat))
            self.db.executemany(
                "insert or ignore into refs values(?,?,?,?)",
                ((a, kind, ident, bucket("alias", a)) for a in sorted(aliases) if a),
            )

    def shard(self, kind, sh):
        if kind == "alias":
            result = defaultdict(list)
            for alias, k, ident in self.db.execute(
                "select a,kind,id from refs where shard=? order by a,kind,id", (sh,)
            ):
                result[alias].append(dict(id=ident, kind=k))
            return result
        records = self.db.execute(
            "select k,k2,data from rows where kind=? and shard=? order by k2,k", (kind, sh)
        )
        if kind == "recording":
            result = defaultdict(list)
            for ident, w, raw in records:
                result[w].append(json.loads(raw))
            return result
        return {ident: json.loads(raw) for ident, _, raw in records}


def write_site(db, out, provenance):
    # Movement recordings remain tied to their own work, with an explicit parent navigation link.
    children = defaultdict(set)
    for ident, raw in db.db.execute("select k,data from rows where kind='work'"):
        parent = json.loads(raw).get("parent_work_id")
        if parent:
            children[parent].add(ident)
    for parent, ids in children.items():
        stored = db.db.execute("select data from rows where kind='work' and k=?", (parent,)).fetchone()
        if stored:
            entity = json.loads(stored[0])
            entity["parts"] = sorted(ids)
            db.db.execute(
                "update rows set data=? where kind='work' and k=?", (canonical(entity), parent)
            )
    db.create_aliases()
    out.mkdir(parents=True, exist_ok=True)
    files = {}
    root = out / "v1"
    root.mkdir(exist_ok=True)

    def save(path, payload):
        target = root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        data = gzip_stable(payload)
        target.write_bytes(data)
        files[path] = dict(
            bytes=len(data),
            sha256=hashlib.sha256(data).hexdigest(),
            plain_sha256=hashlib.sha256(payload).hexdigest(),
        )

    comps = {
        k: json.loads(raw)
        for k, raw in db.db.execute("select k,data from rows where kind='composer'")
        if k in db.seed_composers
    }
    save("core/composers.json.gz", canonical(comps))
    # Keep all keys, including cold entities. There is a fundamental capacity/FPR tradeoff.
    n = db.db.execute("select count(distinct a) from refs").fetchone()[0]
    keys = lambda: (r[0] for r in db.db.execute("select distinct a from refs"))
    from protocol import bloom_stream

    binary = bloom_stream(keys(), n, 1_000_000 - files["core/composers.json.gz"]["bytes"] - 256)
    save("core/bloom.bin.gz", binary)
    for kind, count in FAMILIES.items():
        for idx in range(count):
            sh = f"{idx:02x}"
            save(f"shards/{kind}/{sh}.json.gz", canonical(db.shard(kind, sh)))

    # A standalone web client can use the exact same fold table as Android and Python.
    (out / "fold.json").write_bytes(canonical(FOLD))
    (out / "licenses").mkdir(exist_ok=True)
    shutil.copy(HERE / "licenses" / "OpenCC-Apache-2.0.txt", out / "licenses")
    for path in (HERE / "web").iterdir():
        if path.is_file():
            shutil.copyfile(path, out / path.name)
    counts = dict(db.db.execute("select kind,count(*) from rows group by kind"))
    counts["aliases"] = n
    manifest = dict(
        schema=1,
        normalization="mov1",
        identity_conflicts=db.db.execute("SELECT COUNT(*) FROM disputed").fetchone()[0],
        revision=hashlib.sha256(canonical(files)).hexdigest(),
        files=files,
        counts=counts,
        sources=provenance,
    )
    (root / "manifest.json").write_bytes(canonical(manifest))
    return manifest


def build(args):
    out = Path(args.out).resolve()
    with (
        tempfile.TemporaryDirectory(prefix="mov-catalog-") as tmp,
        closing(sqlite3.connect(Path(tmp) / "staging.db")) as conn,
    ):
        db = Catalog(conn)
        links = json.loads((HERE / "data" / "same-as.json").read_text(encoding="utf-8"))
        if args.same_as:
            links.update(json.loads(Path(args.same_as).read_text(encoding="utf-8")))
        for left, right in links.items():
            db.link(left, right)
        for r in seed.rows():
            db.put(r)
            if r["kind"] == "composer":
                db.seed_composers.add(db.canon(r["id"]))
        provenance = [
            dict(
                source="Mov bootstrap", scope="curated vocabulary + three sourced reference recordings"
            )
        ]
        classical_types = {
            "symphony",
            "concerto",
            "sonata",
            "cantata",
            "oratorio",
            "opera",
            "overture",
            "ballet",
            "symphonic poem",
            "motet",
            "mass",
            "partita",
            "étude",
            "string quartet",
        }

        def keep_mb_work(w):
            if args.scoped_mb or (w.get("type") or "").lower() in classical_types:
                return True
            if db.db.execute(
                "select 1 from rows where kind='work' and k=?", (db.canon("mb:" + w["id"]),)
            ).fetchone():
                return True
            return any(
                db.db.execute(
                    "select 1 from rows where kind='composer' and k=?",
                    (db.canon("mb:" + r["artist"]["id"]),),
                ).fetchone()
                for r in w.get("relations", [])
                if r.get("type") == "composer" and r.get("artist", {}).get("id")
            )

        for key, reader in [
            ("openopus", sources.openopus),
            ("wikidata", lambda p: sources.wikidata(p, conn)),
            ("mb_works", lambda p: sources.mbworks(p, keep_mb_work)),
            ("mb_recordings", lambda p: sources.mbrecordings(p, keep_mb_work)),
            ("rows", sources.objects),
        ]:
            for p in getattr(args, key):
                h = hashlib.sha256()
                with open(p, "rb") as f:
                    while block := f.read(1 << 20):
                        h.update(block)
                totals = 0
                for r in reader(p):
                    db.put(r)
                    totals += 1
                provenance.append(dict(source=key, input_sha256=h.hexdigest(), rows_seen=totals))
        conn.commit()
        manifest = write_site(db, out, provenance)
        print(
            json.dumps(
                {"revision": manifest["revision"], "counts": manifest["counts"]}, ensure_ascii=False
            )
        )
        return manifest


def inspect_site(out):
    root = Path(out) / "v1"
    m = json.loads((root / "manifest.json").read_bytes())
    if hashlib.sha256(canonical(m["files"])).hexdigest() != m["revision"]:
        raise ValueError("revision mismatch")
    expected = {"core/bloom.bin.gz", "core/composers.json.gz"} | {
        f"shards/{k}/{idx:02x}.json.gz" for k, n in FAMILIES.items() for idx in range(n)
    }
    if m["schema"] != 1 or set(m["files"]) != expected:
        raise ValueError("incomplete or incompatible v1 manifest")
    for path, hope in m["files"].items():
        actual = (root / path).read_bytes()
        if len(actual) != hope["bytes"] or hashlib.sha256(actual).hexdigest() != hope["sha256"]:
            raise ValueError("checksum mismatch " + path)
    # Catch internally consistent bytes with broken identity links, not only damaged downloads.
    ids = {kind: set() for kind in ("composer", "performer", "work")}
    work_parents = []
    rec_refs = []
    for kind in ids:
        for file in sorted((root / "shards" / kind).glob("*.gz")):
            for key, row in json.loads(gzip.decompress(file.read_bytes())).items():
                if key != row["id"] or bucket(kind, key) != file.name[:2]:
                    raise ValueError(f"misrouted {kind}: {key}")
                ids[kind].add(key)
                if kind == "work":
                    if row.get("composer_id"):
                        rec_refs.append(("composer", row["composer_id"]))
                    if row.get("parent_work_id"):
                        work_parents.append(row["parent_work_id"])
                    work_parents.extend(row.get("parts", []))
    if not set(work_parents).issubset(ids["work"]):
        raise ValueError("dangling work/part reference")
    for file in (root / "shards/recording").glob("*.gz"):
        for key, records in json.loads(gzip.decompress(file.read_bytes())).items():
            if key not in ids["work"] or bucket("recording", key) != file.name[:2]:
                raise ValueError("orphan recording work: " + key)
            for row in records:
                if row["work_id"] != key:
                    raise ValueError("incorrect recording work: " + row["id"])
                for x in row.get("performer_ids", []):
                    rec_refs.append(("performer", x))
                if row.get("orchestra_id"):
                    rec_refs.append(("performer", row["orchestra_id"]))
    for kind, key in rec_refs:
        if key not in ids[kind]:
            raise ValueError(f"dangling {kind} reference: {key}")
    bitmap = gzip.decompress((root / "core/bloom.bin.gz").read_bytes())
    aliases = set()
    for p in (root / "shards/alias").glob("*.gz"):
        for key, refs in json.loads(gzip.decompress(p.read_bytes())).items():
            if any(r["kind"] not in ids or r["id"] not in ids[r["kind"]] for r in refs):
                raise ValueError("dangling alias target: " + key)
            if bucket("alias", key) != p.name[:2] or not contains(bitmap, key):
                raise ValueError("misrouted or false negative: " + key)
            aliases.add(key)
    # Empirical holdout includes ordinary Chinese text and varied deterministic synthetic unknown strings.
    negatives = {
        norm(x.strip())
        for x in (HERE / "data" / "negatives.txt").read_text(encoding="utf-8").splitlines()
        if x.strip()
    }
    realneg = sorted(negatives - aliases)
    synthetic = [
        norm("mov-negative-" + hashlib.sha256(f"benchmark/{i}".encode()).hexdigest()[:16])
        for i in range(10000)
    ]
    synthetic = [s for s in synthetic if s not in aliases]
    stats = {}
    for label, s in [("fixed_phrases", realneg), ("seeded_nonmembers", synthetic)]:
        stats[label] = {"tested": len(s), "rejected": sum(not contains(bitmap, x) for x in s)}
    sizes = {}
    for k in FAMILIES:
        s = sorted(v["bytes"] for p, v in m["files"].items() if p.startswith("shards/" + k + "/"))
        sizes[k] = {
            "count": len(s),
            "median_bytes": statistics.median(s),
            "p95_bytes": s[int(0.95 * (len(s) - 1))],
            "max_bytes": max(s),
            "over_15_KiB": sum(x > 15 * 1024 for x in s),
        }
    core = sum(v["bytes"] for p, v in m["files"].items() if p.startswith("core/"))
    return {
        "revision": m["revision"],
        "counts": m["counts"],
        "verified_files": len(m["files"]),
        "core_compressed_bytes": core,
        "fold_table_bytes": (Path(out) / "fold.json").stat().st_size,
        "false_negatives": 0,
        "negative_holdouts": stats,
        "shards": sizes,
        "apk_size_ok": core < 1_000_000,
        "holdout_gate": all(
            v["tested"] > 0 and v["rejected"] / v["tested"] >= 0.93 for v in stats.values()
        ),
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    cmd = p.add_subparsers(dest="cmd", required=True)
    b = cmd.add_parser("build")
    b.add_argument("--out", default="build/site")
    b.add_argument("--same-as")
    b.add_argument(
        "--scoped-mb",
        action="store_true",
        help="input MusicBrainz snapshots are already scoped to classical works/recordings",
    )
    for opt in ("openopus", "wikidata", "mb-works", "mb-recordings", "rows"):
        b.add_argument("--" + opt, action="append", default=[])
    v = cmd.add_parser("verify")
    v.add_argument("--out", default="build/site")
    v.add_argument("--strict", action="store_true")
    a = p.parse_args()
    if a.cmd == "build":
        build(a)
    else:
        r = inspect_site(a.out)
        print(json.dumps(r, ensure_ascii=False, indent=2))
        if a.strict and not (r["holdout_gate"] and r["apk_size_ok"]):
            raise SystemExit(2)


if __name__ == "__main__":
    main()
