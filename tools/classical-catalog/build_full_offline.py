#!/usr/bin/env python3
"""Harvest full OpenOpus + Wikidata classical catalog and build offline Android SQLite catalog.db."""

import argparse
from contextlib import closing
import gzip
import hashlib
import json
from pathlib import Path
import re
import sqlite3
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from catalog import Catalog
from protocol import bloom_stream, canonical, norm
import seed
import sources

DOWNLOADS = HERE / "downloads"
ASSETS = HERE.parents[1] / "app/src/main/assets/classical/v1"
DESKTOP_ASSETS = HERE.parents[1] / "desktop/public/classical"
UA = "MovClassicalCatalogBuilder/1.0 (https://github.com/restinnotes/Mov)"

SPARQL_URL = "https://query.wikidata.org/sparql"

# Classical entity categories on Wikidata.
# Each tuple: (slug, kind, role_or_none, sparql_match_clause)
# No popularity cap; we require MusicBrainz P434 OR classical-specific class OR Chinese label
# on broad occupations (like pianist/violinist/composer) to keep pop/jazz noise out while capturing
# virtually every recorded classical artist worldwide.
WD_QUERIES = [
    ("classical_composers", "composer", None,
     "{ ?item wdt:P106 wd:Q21680663 . } UNION { ?item wdt:P106 wd:Q36834 ; wdt:P136 wd:Q9730 . }"),
    ("composers_classical_sub", "composer", None,
     "{ ?item wdt:P106 wd:Q36834 ; wdt:P136 wd:Q8361 . } UNION { ?item wdt:P106 wd:Q36834 ; wdt:P136 wd:Q1344 . } UNION { ?item wdt:P106 wd:Q36834 ; wdt:P136 wd:Q207591 . } UNION { ?item wdt:P106 wd:Q36834 ; wdt:P136 wd:Q189201 . }"),
    ("composers_zh", "composer", None,
     "?item wdt:P106 wd:Q36834 ; wdt:P434 ?mb . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) IN ('zh', 'zh-cn', 'zh-hans'))"),
    ("conductors_mb", "performer", "CONDUCTOR",
     "?item wdt:P106 wd:Q158852 ; wdt:P434 ?mb ."),
    ("conductors_zh", "performer", "CONDUCTOR",
     "?item wdt:P106 wd:Q158852 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) = 'zh')"),
    ("classical_pianists", "performer", "PIANIST",
     "{ ?item wdt:P106 wd:Q61996187 . } UNION { ?item wdt:P106 wd:Q486748 ; wdt:P136 wd:Q9730 . }"),
    ("pianists_mb", "performer", "PIANIST",
     "?item wdt:P106 wd:Q486748 ; wdt:P434 ?mb ."),
    ("pianists_zh", "performer", "PIANIST",
     "?item wdt:P106 wd:Q486748 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) IN ('zh', 'zh-cn', 'zh-hans'))"),
    ("violinists_mb", "performer", "VIOLINIST",
     "?item wdt:P106 wd:Q1259917 ; wdt:P434 ?mb ."),
    ("violinists_zh", "performer", "VIOLINIST",
     "?item wdt:P106 wd:Q1259917 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) = 'zh')"),
    ("cellists_mb", "performer", "CELLIST",
     "?item wdt:P106 wd:Q13219637 ; wdt:P434 ?mb ."),
    ("cellists_zh", "performer", "CELLIST",
     "?item wdt:P106 wd:Q13219637 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) = 'zh')"),
    ("violists", "performer", "VIOLIST",
     "?item wdt:P106 wd:Q12800682 ; wdt:P434 ?mb ."),
    ("harpsichordists", "performer", "HARPSICHORDIST",
     "?item wdt:P106 wd:Q5322166 ."),
    ("organists_mb", "performer", "ORGANIST",
     "?item wdt:P106 wd:Q765778 ; wdt:P434 ?mb ."),
    ("organists_zh", "performer", "ORGANIST",
     "?item wdt:P106 wd:Q765778 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) IN ('zh', 'zh-cn', 'zh-hans'))"),
    ("classical_guitarists", "performer", "GUITARIST",
     "?item wdt:P106 wd:Q12902372 ."),
    ("opera_singers_mb", "performer", "SINGER",
     "?item wdt:P106 wd:Q2865819 ; wdt:P434 ?mb ."),
    ("opera_singers_zh", "performer", "SINGER",
     "?item wdt:P106 wd:Q2865819 . ?item rdfs:label ?zhcheck . FILTER(LANG(?zhcheck) = 'zh')"),
    ("classical_singers_mb", "performer", "SINGER",
     "{ ?item wdt:P106 wd:Q30903 } UNION { ?item wdt:P106 wd:Q186506 } UNION { ?item wdt:P106 wd:Q27914 } UNION { ?item wdt:P106 wd:Q31687 } UNION { ?item wdt:P106 wd:Q27911 } . ?item wdt:P434 ?mb ."),
    ("symphony_orchestras", "performer", "ORCHESTRA",
     "{ ?item wdt:P31 wd:Q239582 } UNION { ?item wdt:P31 wd:Q42998 } UNION { ?item wdt:P31 wd:Q1779923 } ."),
    ("string_quartets", "performer", "ENSEMBLE",
     "{ ?item wdt:P31 wd:Q207338 } UNION { ?item wdt:P31 wd:Q1054149 } ."),
    ("choirs_mb", "performer", "ENSEMBLE",
     "?item wdt:P31 wd:Q131186 ; wdt:P434 ?mb ."),
    ("flutists_oboists_clarinetists_mb", "performer", "PERFORMER",
     "{ ?item wdt:P106 wd:Q12902372 } UNION { ?item wdt:P106 wd:Q16003954 } UNION { ?item wdt:P106 wd:Q118865 } UNION { ?item wdt:P106 wd:Q16003550 } UNION { ?item wdt:P106 wd:Q13414980 } . ?item wdt:P434 ?mb ."),
]

# Avoid short generic single words becoming noisy aliases in broad Wikidata imports.
BAD_SHORT_ALIASES = {
    "bach", "fischer", "richter", "smith", "brown", "young", "white", "black", "green",
    "king", "wood", "hall", "bell", "wolf", "long", "page", "hill", "west", "east",
    "north", "south", "park", "song", "star", "moon", "gold", "rose", "may", "day",
    "live", "love", "time", "work", "play", "part", "book", "band", "jazz", "rock",
    "solo", "duet", "trio", "mass", "aria", "lied", "opus", "symphony", "concerto",
    "sonata", "quartet", "orchestra", "philharmonic", "choir", "chorus", "ensemble",
}


def fetch_bytes(url, timeout=90, headers=None):
    hdrs = {"User-Agent": UA}
    if headers:
        hdrs.update(headers)
    req = urllib.request.Request(url, headers=hdrs)
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                wait = 3 * (attempt + 1)
                print(f"  HTTP {e.code}, retrying in {wait}s...", flush=True)
                time.sleep(wait)
                continue
            raise
        except Exception as e:
            if attempt < 3:
                wait = 3 * (attempt + 1)
                print(f"  Error {e}, retrying in {wait}s...", flush=True)
                time.sleep(wait)
                continue
            raise


def ensure_openopus(force=False):
    DOWNLOADS.mkdir(parents=True, exist_ok=True)
    path = DOWNLOADS / "openopus.json"
    if not path.is_file() or force:
        print("Downloading OpenOpus full dump...", flush=True)
        data = fetch_bytes(sources.OPENOPUS_URL, timeout=90)
        path.write_bytes(data)
    doc = json.loads(path.read_text(encoding="utf-8"))
    print(f"OpenOpus ready: {len(doc.get('composers', []))} composers, "
          f"{sum(len(c.get('works', [])) for c in doc.get('composers', []))} works", flush=True)
    return path


def sparql_query(query, post=False):
    if post:
        data = urllib.parse.urlencode({"query": query}).encode("utf-8")
        req = urllib.request.Request(
            SPARQL_URL,
            data=data,
            headers={
                "User-Agent": UA,
                "Accept": "application/sparql-results+json",
                "Content-Type": "application/x-www-form-urlencoded",
            },
        )
        for attempt in range(4):
            try:
                with urllib.request.urlopen(req, timeout=90) as r:
                    return json.loads(r.read())["results"]["bindings"]
            except urllib.error.HTTPError as e:
                if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                    wait = 4 * (attempt + 1)
                    print(f"  HTTP {e.code}, retrying in {wait}s...", flush=True)
                    time.sleep(wait)
                    continue
                raise
            except Exception as e:
                if attempt < 3:
                    wait = 4 * (attempt + 1)
                    print(f"  Error {e}, retrying in {wait}s...", flush=True)
                    time.sleep(wait)
                    continue
                raise
    url = SPARQL_URL + "?format=json&query=" + urllib.parse.quote(query)
    raw = fetch_bytes(url, timeout=90, headers={"Accept": "application/sparql-results+json"})
    return json.loads(raw)["results"]["bindings"]


ZH_LANG_FILTER = '"zh", "zh-cn", "zh-hans", "zh-sg", "zh-tw", "zh-hk", "zh-hant"'


def enrich_zh_labels_and_aliases(qids, force=False):
    """Fetch ALL Chinese label variants (zh-cn/zh-hans/zh-tw/zh-hk/zh-hant/zh) and skos:altLabel
    for every harvested QID so Mainland Simplified Chinese transliterations are never dropped when
    Wikidata's bare `zh` label uses a regional variant (e.g. 帕西·葛人傑 vs 珀西·格兰杰)."""
    cache_path = DOWNLOADS / "wd_zh_enrichment.json"
    enriched = {}
    if cache_path.is_file() and not force:
        try:
            enriched = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            enriched = {}

    done_key = "__done_qids__"
    done_set = set(enriched.get(done_key, []))
    missing = [q for q in sorted(set(qids)) if q not in done_set]
    if not missing:
        print(f"  [cached] zh enrichment covers all {len(done_set):,} QIDs", flush=True)
        return enriched

    batch_size = 500
    total_batches = (len(missing) + batch_size - 1) // batch_size
    print(f"  Enriching zh labels/aliases for {len(missing):,} QIDs ({total_batches} batches)...", flush=True)
    for idx in range(0, len(missing), batch_size):
        batch = missing[idx:idx + batch_size]
        vals = " ".join(f"wd:{q}" for q in batch)
        q = f"""
        SELECT ?item ?val ?src WHERE {{
          VALUES ?item {{ {vals} }}
          {{
            ?item rdfs:label ?val .
            FILTER(LANG(?val) IN ({ZH_LANG_FILTER}))
            BIND("L" AS ?src)
          }} UNION {{
            ?item skos:altLabel ?val .
            FILTER(LANG(?val) IN ({ZH_LANG_FILTER}))
            BIND("A" AS ?src)
          }}
        }}
        """
        try:
            bindings = sparql_query(q, post=True)
        except Exception as e:
            print(f"  [WARN] zh batch {idx // batch_size + 1}/{total_batches} failed ({e}); splitting...", flush=True)
            bindings = []
            for sub_i in range(0, len(batch), 100):
                sub = batch[sub_i:sub_i + 100]
                sub_vals = " ".join(f"wd:{x}" for x in sub)
                sub_q = q.replace(vals, sub_vals)
                try:
                    bindings.extend(sparql_query(sub_q, post=True))
                except Exception as e2:
                    print(f"  [ERROR] sub-batch skipped: {e2}", flush=True)
                time.sleep(0.5)

        for b in bindings:
            qid = b.get("item", {}).get("value", "").rsplit("/", 1)[-1]
            val = b.get("val", {}).get("value", "").strip()
            src = b.get("src", {}).get("value", "L")
            if not qid or not val:
                continue
            entry = enriched.setdefault(qid, {"labels": [], "alt": []})
            bucket = "labels" if src == "L" else "alt"
            if val not in entry[bucket]:
                entry[bucket].append(val)

        done_set.update(batch)
        batch_num = idx // batch_size + 1
        if batch_num % 20 == 0 or batch_num == total_batches:
            enriched[done_key] = sorted(done_set)
            cache_path.write_text(json.dumps(enriched, ensure_ascii=False), encoding="utf-8")
            print(f"    zh enrichment progress: {batch_num}/{total_batches} ({len(done_set):,} QIDs)", flush=True)
        time.sleep(0.25)

    return enriched


def fetch_wd_category(slug, kind, role, match_clause, force=False):
    cache = DOWNLOADS / f"wd_{slug}.json"
    if cache.is_file() and not force:
        rows = json.loads(cache.read_text(encoding="utf-8"))
        print(f"  [cached] {slug}: {len(rows)} rows", flush=True)
        return rows

    q = f"""
    SELECT ?item ?labelEn ?labelZh ?mb ?birth ?death
    WHERE {{
      {match_clause}
      OPTIONAL {{ ?item rdfs:label ?labelEn . FILTER(LANG(?labelEn) = "en") }}
      OPTIONAL {{ ?item rdfs:label ?labelZh . FILTER(LANG(?labelZh) = "zh") }}
      OPTIONAL {{ ?item wdt:P434 ?mb . }}
      OPTIONAL {{ ?item wdt:P569 ?birth . }}
      OPTIONAL {{ ?item wdt:P570 ?death . }}
    }}
    """
    print(f"  Fetching Wikidata {slug}...", flush=True)
    try:
        bindings = sparql_query(q)
    except Exception as e:
        print(f"  [WARN] {slug} failed ({e}); trying slimmer query...", flush=True)
        q_slim = f"""
        SELECT ?item ?labelEn ?labelZh ?mb
        WHERE {{
          {match_clause}
          OPTIONAL {{ ?item rdfs:label ?labelEn . FILTER(LANG(?labelEn) = "en") }}
          OPTIONAL {{ ?item rdfs:label ?labelZh . FILTER(LANG(?labelZh) = "zh") }}
          OPTIONAL {{ ?item wdt:P434 ?mb . }}
        }}
        """
        try:
            bindings = sparql_query(q_slim)
        except Exception as e2:
            print(f"  [ERROR] {slug} skipped after retry: {e2}", flush=True)
            return []

    by_qid = {}
    for b in bindings:
        uri = b.get("item", {}).get("value", "")
        qid = uri.rsplit("/", 1)[-1]
        if not re.match(r"^Q\d+$", qid):
            continue
        rec = by_qid.get(qid)
        if rec is None:
            rec = {
                "qid": qid,
                "kind": kind,
                "role": role,
                "name": "",
                "labels": [],
                "mb": None,
                "birth": None,
                "death": None,
            }
            by_qid[qid] = rec
        for k in ("labelEn", "labelZh"):
            v = b.get(k, {}).get("value", "").strip()
            if v and v not in rec["labels"]:
                rec["labels"].append(v)
        en = b.get("labelEn", {}).get("value", "").strip()
        if en and not rec["name"]:
            rec["name"] = en
        mb = b.get("mb", {}).get("value", "").strip()
        if mb and not rec["mb"]:
            rec["mb"] = mb
        if rec["birth"] is None:
            rec["birth"] = sources.year(b.get("birth", {}).get("value", ""))
        if rec["death"] is None:
            rec["death"] = sources.year(b.get("death", {}).get("value", ""))

    out = []
    for rec in by_qid.values():
        if not rec["labels"]:
            continue
        if not rec["name"]:
            rec["name"] = rec["labels"][0]
        out.append(rec)
    cache.write_text(json.dumps(out, ensure_ascii=False), encoding="utf-8")
    print(f"  [fetched] {slug}: {len(out)} rows", flush=True)
    time.sleep(1.0)
    return out


def clean_alias(a, is_alt=False):
    s = a.strip()
    if not s or len(s) > 120:
        return None
    # Strip parenthetical disambiguations like "John Williams (guitarist)" or "彼得·施密特 (设计师)"
    s = re.sub(r"\s*[\(（][^\)\）]{1,40}[\)）]\s*$", "", s).strip()
    if is_alt and any(sep in s for sep in (",", "，", ";", "；")):
        return None
    n = norm(s)
    if not n or n in BAD_SHORT_ALIASES:
        return None
    has_cjk = any("\u4e00" <= ch <= "\u9fff" for ch in s)
    if has_cjk:
        # For bulk Wikidata skos:altLabel, require >= 3 CJK chars (prevents 2-char noisy surnames
        # like 富勒/甘地 while keeping 格兰杰/多尼采蒂/珀西·格兰杰/伊戈尔·列维特).
        min_len = 3 if is_alt else 2
        if len(n) < min_len:
            return None
    else:
        # Require at least 2 words OR length >= 7 for non-CJK harvested names
        # (protects against random 4-letter words while preserving full names & ensembles).
        if " " not in s and len(n) < 7:
            return None
        if len(n) < 4:
            return None
    return s


GENERIC_WORK_HEADS = {
    "sonata", "sonatas", "symphony", "symphonies", "concerto", "concertos", "prelude", "preludes",
    "etude", "etudes", "nocturne", "nocturnes", "waltz", "waltzes", "quartet", "trio", "quintet",
    "variations", "fantasia", "fantasy", "overture", "cantata", "mass", "requiem", "suite", "suites",
    "partita", "partitas", "fugue", "fugues", "capriccio", "intermezzo", "rhapsody", "scherzo",
    "ballade", "mazurka", "polonaise", "impromptu", "serenade", "divertimento", "elegy", "romance",
    "lied", "lieder", "song", "songs", "chorale", "motet", "madrigal", "aria", "minuet", "gavotte",
    "pianosonata", "violinsonata", "cellosonata", "stringquartet", "pianoconcerto", "violinconcerto",
    "celloconcerto", "pianotrio", "pianoquintet", "preludeandfugue", "themeandvariations",
}

OPENOPUS_DESC_TAIL_RE = re.compile(
    r",\s*(?:folk\s+song|for\s+|clog\s+dance|passacaglia|song\s+for|march\s+for|"
    r"piece\s+for|work\s+for|dance\s+for|chorus|orchestra|ballet|opera|incidental|"
    r"arr(?:anged|\.)|transcr(?:ibed|\.)|BFMS|RMTB|Op\.|WoO|BWV|KV?|Hob\.|RV)\b",
    re.I,
)


def openopus_short_work_aliases(title):
    """Derive clean short-title alias from verbose OpenOpus titles like
    'Country Gardens, folk song, BFMS 22' -> 'Country Gardens'."""
    m = OPENOPUS_DESC_TAIL_RE.search(title)
    if not m:
        return []
    head = title[:m.start()].strip(" ,;:-–—")
    n = norm(head)
    if len(n) < 6 or n in GENERIC_WORK_HEADS or n in BAD_SHORT_ALIASES:
        return []
    return [head]


def years_compatible(b1, d1, b2, d2):
    if b1 is not None and b2 is not None and abs(b1 - b2) > 2:
        return False
    if d1 is not None and d2 is not None and abs(d1 - d2) > 2:
        return False
    return True


def build_catalog_db(openopus_path, wd_rows, out_dir, zh_enrichment=None):
    out_dir.mkdir(parents=True, exist_ok=True)
    work_db_path = DOWNLOADS / "staging_catalog.sqlite"
    if work_db_path.exists():
        work_db_path.unlink()
    zh_enrichment = zh_enrichment or {}

    with closing(sqlite3.connect(work_db_path)) as conn:
        db = Catalog(conn)
        for src, dst in json.loads((HERE / "data/same-as.json").read_bytes()).items():
            db.link(src, dst)

        print("Loading reviewed seed rows...", flush=True)
        seed_kinds_by_id = {}
        seed_names_by_kind = {"composer": {}, "performer": {}}
        oo_composers_by_norm = {}
        for row in seed.rows():
            db.put(row)
            k = db.canon(row["id"])
            seed_kinds_by_id.setdefault(k, set()).add(row["kind"])
            if row["kind"] in seed_names_by_kind and row.get("name"):
                seed_names_by_kind[row["kind"]][norm(row["name"])] = k

        print("Loading OpenOpus full catalog...", flush=True)
        oo_count = 0
        for row in sources.openopus(openopus_path):
            if row["kind"] == "work":
                extra = openopus_short_work_aliases(row.get("name", ""))
                if extra:
                    row["aliases"] = list(dict.fromkeys([*row.get("aliases", []), *extra]))
            db.put(row)
            if row["kind"] == "composer":
                k = db.canon(row["id"])
                seed_kinds_by_id.setdefault(k, set()).add("composer")
                if row.get("name"):
                    nk = norm(row["name"])
                    seed_names_by_kind["composer"].setdefault(nk, k)
                    if k.startswith("oo:"):
                        oo_composers_by_norm[nk] = (k, row.get("birth"), row.get("death"))
            oo_count += 1
        print(f"  Loaded {oo_count:,} OpenOpus rows", flush=True)

        print("Merging Wikidata classical entities...", flush=True)
        merged_wd = {}
        for r in wd_rows:
            # Audio recording era began ~1898: historical musicians who died before 1898
            # cannot be recording performers (avoids turning Liszt/Bach/Beethoven into dual-role).
            if r["kind"] == "performer" and r["death"] is not None and r["death"] < 1898:
                continue
            key = (r["qid"], r["kind"])
            cur = merged_wd.get(key)
            if cur is None:
                cur = {
                    "qid": r["qid"],
                    "kind": r["kind"],
                    "name": r["name"],
                    "roles": set(),
                    "labels": set(),
                    "alt_labels": set(),
                    "mb": r["mb"],
                    "birth": r["birth"],
                    "death": r["death"],
                }
                merged_wd[key] = cur
            if r["role"]:
                cur["roles"].add(r["role"])
            cur["labels"].update(r["labels"])
            extra_zh = zh_enrichment.get(r["qid"])
            if isinstance(extra_zh, dict):
                cur["labels"].update(extra_zh.get("labels", []))
                cur["alt_labels"].update(extra_zh.get("alt", []))
            if not cur["mb"] and r["mb"]:
                cur["mb"] = r["mb"]
            if cur["birth"] is None and r["birth"] is not None:
                cur["birth"] = r["birth"]
            if cur["death"] is None and r["death"] is not None:
                cur["death"] = r["death"]

        wd_added = 0
        oo_enriched = 0
        explicit_composers = set()
        for cur in merged_wd.values():
            wd_id = "wd:" + cur["qid"]
            canon_id = db.canon(wd_id)
            if canon_id == wd_id and cur["mb"]:
                mb_canon = db.canon("mb:" + cur["mb"])
                if mb_canon != "mb:" + cur["mb"]:
                    canon_id = mb_canon

            aliases = sorted({
                *(a for raw in cur["labels"] if (a := clean_alias(raw, is_alt=False))),
                *(a for raw in cur["alt_labels"] if (a := clean_alias(raw, is_alt=True))),
            })
            if not aliases:
                continue

            # If this Wikidata composer matches an OpenOpus composer (same normalized name + compatible
            # lifespan), merge Wikidata's multilingual labels/aliases ONTO the OpenOpus composer instead
            # of dropping them! (Fixes 136/137 OpenOpus composers missing Chinese aliases.)
            norm_name = norm(cur["name"])
            if cur["kind"] == "composer" and norm_name in oo_composers_by_norm:
                oo_id, oo_birth, oo_death = oo_composers_by_norm[norm_name]
                if oo_id != canon_id and years_compatible(oo_birth, oo_death, cur["birth"], cur["death"]):
                    db.put({
                        "kind": "composer",
                        "id": oo_id,
                        "name": cur["name"],
                        "aliases": aliases,
                        "provenance": ["https://www.wikidata.org/wiki/" + cur["qid"]],
                    })
                    oo_enriched += 1
                    continue

            # Keep secondary composer identities for explicit credits. Do not give
            # a bare performer name a second automatic vote in title recognition.
            existing_kinds = seed_kinds_by_id.get(canon_id)
            if existing_kinds is not None and cur["kind"] not in existing_kinds:
                if cur["kind"] != "composer" or "performer" not in existing_kinds or db.canon(wd_id) != canon_id:
                    continue
                explicit_composers.add(canon_id)
            if cur["qid"] == "Q272184":
                aliases.append("Henryk Wieniawski")
            # Do not let an obscure homonym with the exact same canonical name steal a reviewed
            # major composer/orchestra (e.g. Dresden violinist Franz Schubert Q322989, dup Philharmonia Q12077267).
            reviewed_owner = seed_names_by_kind.get(cur["kind"], {}).get(norm_name)
            if reviewed_owner is not None and reviewed_owner != canon_id:
                continue
            same_as = []
            if cur["mb"]:
                same_as.append("mb:" + cur["mb"])
            row = {
                "kind": cur["kind"],
                "id": wd_id,
                "name": cur["name"],
                "aliases": aliases,
                "same_as": same_as,
                "provenance": ["https://www.wikidata.org/wiki/" + cur["qid"]],
            }
            if cur["kind"] == "performer":
                row["roles"] = sorted(cur["roles"]) or ["PERFORMER"]
            if cur["birth"] is not None:
                row["birth"] = cur["birth"]
            if cur["death"] is not None:
                row["death"] = cur["death"]
            db.put(row)
            wd_added += 1
        print(f"  Merged {wd_added:,} Wikidata entity records (enriched {oo_enriched:,} OpenOpus composers with zh aliases)", flush=True)

        print("Building normalized alias index...", flush=True)
        db.create_aliases()
        conn.executemany("DELETE FROM refs WHERE kind='composer' AND id=?",
                         ((key,) for key in sorted(explicit_composers)))
        conn.commit()

        # Export lean read-only SQLite for Android assets
        target_db = out_dir / "catalog.db"
        if target_db.exists():
            target_db.unlink()
        with closing(sqlite3.connect(target_db)) as out:
            out.executescript("""
                PRAGMA page_size = 4096;
                PRAGMA journal_mode = OFF;
                PRAGMA synchronous = OFF;
                CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT NOT NULL) WITHOUT ROWID;
                CREATE TABLE alias(k TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL,
                    PRIMARY KEY(k, kind, id)) WITHOUT ROWID;
                CREATE TABLE composer(id TEXT PRIMARY KEY, data TEXT NOT NULL) WITHOUT ROWID;
                CREATE TABLE performer(id TEXT PRIMARY KEY, data TEXT NOT NULL) WITHOUT ROWID;
                CREATE TABLE work(id TEXT PRIMARY KEY, data TEXT NOT NULL) WITHOUT ROWID;
                CREATE TABLE published_set(genre TEXT NOT NULL, cat TEXT NOT NULL, work_id TEXT NOT NULL, count INTEGER NOT NULL,
                    PRIMARY KEY(genre, cat, work_id)) WITHOUT ROWID;
                CREATE TABLE recording(work_id TEXT NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL,
                    PRIMARY KEY(work_id, id)) WITHOUT ROWID;
            """)
            counts = {"composer": 0, "performer": 0, "work": 0, "recording": 0, "alias": 0}
            for kind, ident, work_id, raw in conn.execute("SELECT kind, k, k2, data FROM rows ORDER BY kind, k, k2"):
                obj = json.loads(raw)
                for drop in ("aliases", "provenance"):
                    obj.pop(drop, None)
                text = json.dumps(obj, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
                if kind == "recording":
                    out.execute("INSERT INTO recording VALUES(?,?,?)", (work_id, ident, text))
                else:
                    out.execute(f"INSERT INTO {kind} VALUES(?,?)", (ident, text))
                    if kind == "work" and obj.get("member_count") and obj.get("catalog") and obj.get("genre"):
                        out.execute(
                            "INSERT OR IGNORE INTO published_set VALUES(?,?,?,?)",
                            (obj["genre"], norm(obj["catalog"]), ident, int(obj["member_count"])),
                        )
                counts[kind] += 1

            alias_keys = []
            last_k = None
            batch = []
            for a, kind, ident in conn.execute("SELECT a, kind, id FROM refs ORDER BY a, kind, id"):
                batch.append((a, kind, ident))
                if a != last_k:
                    alias_keys.append(a)
                    last_k = a
                if len(batch) >= 10000:
                    out.executemany("INSERT INTO alias VALUES(?,?,?)", batch)
                    counts["alias"] += len(batch)
                    batch.clear()
            if batch:
                out.executemany("INSERT INTO alias VALUES(?,?,?)", batch)
                counts["alias"] += len(batch)

            out.executemany("INSERT INTO meta VALUES(?,?)", [
                ("schema", "1"),
                ("composers", str(counts["composer"])),
                ("performers", str(counts["performer"])),
                ("works", str(counts["work"])),
                ("recordings", str(counts["recording"])),
                ("aliases", str(counts["alias"])),
                ("distinct_alias_keys", str(len(alias_keys))),
            ])
            out.commit()
            out.execute("VACUUM")
            out.commit()

        print("Building Bloom filter...", flush=True)
        bloom_bytes = bloom_stream(iter(alias_keys), len(alias_keys))
        (out_dir / "catalog_bloom.bin").write_bytes(bloom_bytes)

        db_bytes = target_db.read_bytes()
        sha = hashlib.sha256(db_bytes).hexdigest()
        print("\n=== FULL OFFLINE CATALOG BUILT ===", flush=True)
        print(f"  Composers:   {counts['composer']:,}")
        print(f"  Performers:  {counts['performer']:,}")
        print(f"  Works:       {counts['work']:,}")
        print(f"  Recordings:  {counts['recording']:,}")
        print(f"  Alias rows:  {counts['alias']:,} ({len(alias_keys):,} distinct keys)")
        print(f"  catalog.db:        {len(db_bytes):,} B ({len(db_bytes)/1024/1024:.2f} MiB raw)")
        print(f"  catalog_bloom.bin: {len(bloom_bytes):,} B ({len(bloom_bytes)/1024:.1f} KiB)")
        print(f"  SHA-256:     {sha[:16]}...")

        if DESKTOP_ASSETS.is_dir():
            export_desktop_bundle(target_db, DESKTOP_ASSETS / "catalog-full.json.gz")


def export_desktop_bundle(catalog_db_path, out_gz_path):
    """Export catalog.db into an integer-indexed gzipped JSON bundle for Mov Desktop
    so Desktop shares 100% of Android's full offline classical catalog synchronously."""
    with closing(sqlite3.connect(catalog_db_path)) as con:
        cur = con.cursor()
        c_rows, c_idx = [], {}
        for cid, raw in cur.execute("SELECT id, data FROM composer ORDER BY id"):
            d = json.loads(raw)
            c_idx[cid] = len(c_rows)
            c_rows.append([cid, d.get("name", ""), d.get("birth"), d.get("death"), d.get("period")])

        p_rows, p_idx = [], {}
        for pid, raw in cur.execute("SELECT id, data FROM performer ORDER BY id"):
            d = json.loads(raw)
            p_idx[pid] = len(p_rows)
            p_rows.append([
                pid,
                d.get("name", ""),
                d.get("roles") or [],
                d.get("birth"),
                d.get("death"),
                1 if d.get("credit_only") else 0,
            ])

        w_rows, w_idx = [], {}
        for wid, raw in cur.execute("SELECT id, data FROM work ORDER BY id"):
            d = json.loads(raw)
            w_idx[wid] = len(w_rows)
            w_rows.append([
                wid,
                d.get("name", ""),
                d.get("composer_id", ""),
                d.get("catalog"),
                d.get("genre"),
                d.get("solo_role"),
            ])

        ps_rows = [list(row) for row in cur.execute("SELECT genre, cat, work_id, count FROM published_set ORDER BY genre, cat, work_id")]

        r_rows = []
        for wid, rid, raw in cur.execute("SELECT work_id, id, data FROM recording ORDER BY work_id, id"):
            d = json.loads(raw)
            r_rows.append([
                wid,
                rid,
                d.get("year"),
                d.get("begin"),
                d.get("end"),
                d.get("performer_ids") or [],
                d.get("source_ids") or [],
                d.get("reference_codes") or [],
            ])

        # Flat [kindCode, entityIdx, ...] pairs: 0=composer, 1=performer, 2=work
        aliases = {}
        for k, kind, eid in cur.execute("SELECT k, kind, id FROM alias ORDER BY k, kind, id"):
            if kind == "composer":
                idx = c_idx.get(eid)
                if idx is None:
                    continue
                code = 0
            elif kind == "performer":
                idx = p_idx.get(eid)
                if idx is None:
                    continue
                code = 1
            elif kind == "work":
                idx = w_idx.get(eid)
                if idx is None:
                    continue
                code = 2
            else:
                continue
            bucket = aliases.get(k)
            if bucket is None:
                aliases[k] = [code, idx]
            else:
                bucket.extend((code, idx))

    payload = json.dumps(
        {"v": 2, "c": c_rows, "p": p_rows, "w": w_rows, "ps": ps_rows, "r": r_rows, "a": aliases},
        ensure_ascii=False,
        separators=(",", ":"),
    ).encode("utf-8")
    gz_bytes = gzip.compress(payload, compresslevel=9, mtime=0)
    out_gz_path.parent.mkdir(parents=True, exist_ok=True)
    out_gz_path.write_bytes(gz_bytes)
    print(
        f"  Desktop bundle:    {out_gz_path} ({len(gz_bytes):,} B / {len(gz_bytes)/1024/1024:.2f} MiB gz, "
        f"{len(payload)/1024/1024:.2f} MiB raw)",
        flush=True,
    )


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--force", action="store_true", help="re-download OpenOpus & Wikidata caches")
    p.add_argument("--export-desktop-only", action="store_true", help="only export desktop catalog-full.json.gz from existing catalog.db")
    p.add_argument("--out", type=Path, default=ASSETS)
    args = p.parse_args()

    if args.export_desktop_only:
        export_desktop_bundle(args.out / "catalog.db", DESKTOP_ASSETS / "catalog-full.json.gz")
        return

    oo = ensure_openopus(force=args.force)
    all_wd = []
    for slug, kind, role, clause in WD_QUERIES:
        all_wd.extend(fetch_wd_category(slug, kind, role, clause, force=args.force))
    all_qids = [r["qid"] for r in all_wd]
    zh_enrichment = enrich_zh_labels_and_aliases(all_qids, force=args.force)
    build_catalog_db(oo, all_wd, args.out, zh_enrichment=zh_enrichment)


if __name__ == "__main__":
    main()
