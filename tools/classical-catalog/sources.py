"""Read public snapshots offline. Never interrogates Mov user data or downloads media."""

import bz2
import gzip
import hashlib
import json
import lzma
import re
import tarfile
from contextlib import contextmanager
from pathlib import Path

from protocol import canonical

OPENOPUS_URL = "https://api.openopus.org/work/dump.json"
ROOTS = {"Q61996187": "PIANIST", "Q158852": "CONDUCTOR", "Q1259917": "VIOLINIST", "Q36834": "COMPOSER"}
CATALOG = re.compile(
    r"(?<![A-Za-z])(?:op(?:us)?|WoO|KV?|BWV|D|RV|Hob|HWV|TWV|S)[.\s]*\d+[a-z]?(?:[/:]\d+)?\b", re.I
)
MB_PERFORM = {
    "instrument": "PERFORMER",
    "performer": "PERFORMER",
    "vocal": "VOCALIST",
    "conductor": "CONDUCTOR",
    "chorus master": "CONDUCTOR",
    "orchestra": "ORCHESTRA",
    "performing orchestra": "ORCHESTRA",
    "concertmaster": "VIOLINIST",
}
MUSICAL_ROLES = {
    "piano": "PIANIST",
    "violin": "VIOLINIST",
    "cello": "CELLIST",
    "viola": "VIOLIST",
    "organ": "ORGANIST",
    "fortepiano": "PIANIST",
}


@contextmanager
def text_input(path):
    path = Path(path)
    if path.name.endswith((".tar.xz", ".tar.gz", ".tar.bz2", ".tar")):
        with tarfile.open(path, "r|*") as tf:
            for member in tf:
                # Only read the JSON dump member, never extract arbitrary archive paths.
                if member.isfile() and Path(member.name).parent.name in ("mbdump", "wikidump"):
                    # TextIOWrapper's seekability probe is unsupported on tarfile._Stream.
                    # Iterate bytes directly and decode complete NDJSON UTF-8 lines.
                    with tf.extractfile(member) as f:
                        yield (raw.decode("utf-8") for raw in f)
                    return
            raise ValueError("no mbdump/<entity> in " + str(path))
    else:
        op = {".gz": gzip.open, ".bz2": bz2.open, ".xz": lzma.open}.get(path.suffix, open)
        with op(path, "rt", encoding="utf-8") as f:
            yield f


def objects(path):
    """NDJSON, Wikidata array (one entity/line), or Special:EntityData response."""
    with text_input(path) as src:
        for n, line in enumerate(src, 1):
            s = line.strip().strip(",").strip()
            if not s or s in ("[", "]"):
                continue
            try:
                obj = json.loads(s)
            except ValueError as e:
                raise ValueError(f"{path}:{n}: expected one entity per line") from e
            if isinstance(obj, dict) and isinstance(obj.get("entities"), dict):
                yield from obj["entities"].values()
            else:
                yield from (obj if isinstance(obj, list) else [obj])


def year(value):
    m = re.match(r"^\+?(\d{4})(?:[-T]|$)", value or "")
    return int(m[1]) if m else None


def named_id(prefix, *parts):
    return prefix + hashlib.sha256(canonical(parts)).hexdigest()[:32]


def openopus(path):
    with text_input(path) as stream:
        doc = json.load(stream)
    if (
        not isinstance(doc.get("composers"), list)
        or str(doc.get("status", {}).get("success", "true")).lower() != "true"
    ):
        raise ValueError("not a successful Open Opus full work dump")
    for c in doc["composers"]:
        name = c.get("complete_name") or c["name"]
        # The official full dump may omit *all* numeric IDs.
        cid = (
            "oo:" + str(c["id"])
            if c.get("id") is not None
            else named_id("oo:composer-", name, c.get("birth"))
        )
        yield dict(
            kind="composer",
            id=cid,
            name=name,
            aliases=[c["name"]],
            period=c.get("epoch"),
            birth=year(c.get("birth")),
            death=year(c.get("death")),
            provenance=[OPENOPUS_URL],
        )
        seen = {}
        for w in c.get("works", []):
            title = w["title"]
            wid = (
                "oo:work-" + str(w["id"])
                if w.get("id") is not None
                else named_id("oo:work-", cid, title, w.get("subtitle"))
            )
            # Some anonymous rows have the same displayed title and subtitle even inside
            # one composer's dump. No recording evidence licenses merging those works.
            if w.get("id") is None:
                seen[wid] = seen.get(wid, 0) + 1
                if seen[wid] > 1:
                    wid = wid + "~" + str(seen[wid])
            cats = CATALOG.findall(title)
            yield dict(
                kind="work",
                id=wid,
                composer_id=cid,
                name=title,
                aliases=[],
                catalog=cats[0] if cats else None,
                catalogs=cats,
                period=c.get("epoch"),
                genre=w.get("genre"),
                provenance=[OPENOPUS_URL],
            )


def claims(entity, prop):
    for claim in entity.get("claims", {}).get(prop, []):
        if claim.get("rank") == "deprecated":
            continue
        val = claim.get("mainsnak", {}).get("datavalue", {}).get("value")
        if val is not None:
            yield val


def claims_ids(ent, prop):
    return [v["id"] for v in claims(ent, prop) if isinstance(v, dict) and v.get("id")]


def wd_year(ent, prop):
    # Imprecise centuries or uncertain/conflicting values cannot establish someone's lifetime.
    ys = {
        year(v.get("time"))
        for v in claims(ent, prop)
        if isinstance(v, dict) and v.get("precision", 0) >= 9
    }
    return ys.pop() if len(ys) == 1 else None


def wikidata(path, db):
    # Two streaming passes, disk-backed subclass closure. No OFFSET pagination/truncation.
    db.executescript(
        "DROP TABLE IF EXISTS wd_edge; CREATE TEMP TABLE wd_edge(parent TEXT,child TEXT, PRIMARY KEY(parent,child)) WITHOUT ROWID;"
    )
    for e in objects(path):
        if not e.get("id"):
            continue
        db.executemany(
            "INSERT OR IGNORE INTO wd_edge VALUES (?,?)", ((p, e["id"]) for p in claims_ids(e, "P279"))
        )
    roles = {}
    for qid, role in ROOTS.items():
        for (sub,) in db.execute(
            "WITH RECURSIVE children(id) AS (VALUES (?) UNION SELECT wd_edge.child FROM wd_edge JOIN children ON wd_edge.parent=children.id) SELECT id FROM children",
            (qid,),
        ):
            roles.setdefault(sub, set()).add(role)
    for e in objects(path):
        if not e.get("id"):
            continue
        rs = set().union(*(roles.get(i, ()) for i in claims_ids(e, "P106")))
        if not rs:
            continue
        labels = e.get("labels", {})
        name = next(
            (
                labels[k]["value"]
                for k in ["en", "zh-hans", "zh", "de", "fr", "pl", "mul"]
                if k in labels
            ),
            None,
        )
        name = name or next((v["value"] for v in labels.values() if v.get("value")), None)
        if not name:
            continue
        # No Chinese label is required. Include native names; no notoriety/sitelink filter.
        names = {v["value"] for v in labels.values() if v.get("value")}
        names.update(a["value"] for als in e.get("aliases", {}).values() for a in als if a.get("value"))
        args = dict(
            id="wd:" + e["id"],
            name=name,
            aliases=sorted(names - {name}),
            birth=wd_year(e, "P569"),
            death=wd_year(e, "P570"),
            provenance=["https://www.wikidata.org/wiki/" + e["id"]],
            same_as=["mb:" + i for i in claims(e, "P434") if isinstance(i, str)],
        )
        if "COMPOSER" in rs:
            yield dict(kind="composer", roles=[], **args)
        if rs - {"COMPOSER"}:
            yield dict(kind="performer", roles=sorted(rs - {"COMPOSER"}), **args)
    db.execute("DROP TABLE wd_edge")


def artist_row(a, kind, roles):
    return dict(
        kind=kind,
        id="mb:" + a["id"],
        name=a["name"],
        aliases=[v["name"] for v in a.get("aliases", []) if v.get("name")],
        roles=roles,
        provenance=["https://musicbrainz.org/artist/" + a["id"]],
    )


def mbworks(path, accept=lambda w: True):
    for w in objects(path):
        if not accept(w):
            continue
        authors = [
            r["artist"]
            for r in w.get("relations", [])
            if r.get("type") == "composer" and r.get("artist", {}).get("id")
        ]
        for a in authors:
            yield artist_row(a, "composer", [])
        cats = CATALOG.findall(w["title"])
        # Do not invent a composer for collaborative works or for a movement without credits.
        yield dict(
            kind="work",
            id="mb:" + w["id"],
            name=w["title"],
            composer_id="mb:" + authors[0]["id"] if len(authors) == 1 else None,
            composer_ids=sorted({"mb:" + a["id"] for a in authors}),
            catalog=cats[0] if cats else None,
            catalogs=cats,
            aliases=[a["name"] for a in w.get("aliases", []) if a.get("name")],
            genre=w.get("type"),
            provenance=["https://musicbrainz.org/work/" + w["id"]],
        )


def mbrecordings(path, accept=lambda w: True):
    for r in objects(path):
        rels = r.get("relations", [])
        works = [
            rel
            for rel in rels
            if rel.get("type") == "performance"
            and rel.get("work", {}).get("id")
            and accept(rel["work"])
        ]
        if not works:
            continue
        performers = set()
        orchestras = set()
        credits = []
        for rel in rels:
            role = MB_PERFORM.get(rel.get("type"))
            a = rel.get("artist")
            if not role or not a or not a.get("id"):
                continue
            exact_roles = {
                MUSICAL_ROLES[x] for x in (rel.get("attributes") or []) if x in MUSICAL_ROLES
            }
            ar = sorted(exact_roles or {role})
            if a.get("type") == "Orchestra":
                ar = ["ORCHESTRA"]
            yield artist_row(a, "performer", ar)
            performers.add("mb:" + a["id"])
            if "ORCHESTRA" in ar:
                orchestras.add("mb:" + a["id"])
        for c in r.get("artist-credit", []):
            a = c.get("artist", {}) if isinstance(c, dict) else {}
            if not a.get("id") or not a.get("name"):
                continue
            aid = "mb:" + a["id"]
            credits.append({"id": aid, "name": c.get("name") or a["name"]})
            # Unqualified MB credit can be the composer. It is a *candidate*, never a
            # confirmed performance. Still preserve historical musicians unknown to WD.
            if aid not in performers:
                row = artist_row(a, "performer", [])
                row["credit_only"] = True
                yield row
        for rel in works:
            w = rel["work"]
            wid = "mb:" + w["id"]
            link = "https://musicbrainz.org/recording/" + r["id"]
            if w.get("title"):
                yield dict(
                    kind="work",
                    id=wid,
                    name=w["title"],
                    aliases=[],
                    composer_id=None,
                    catalog=None,
                    genre=w.get("type"),
                    provenance=["https://musicbrainz.org/work/" + w["id"]],
                )
            begin, end = rel.get("begin"), rel.get("end")
            y = year(begin) if not end or year(end) == year(begin) else None
            if y is None and not begin:
                y = year(end)
            yield dict(
                kind="recording",
                id="mb:" + r["id"],
                name=r["title"],
                work_id=wid,
                performer_ids=sorted(performers),
                artist_credits=credits,
                year=y,
                date_begin=begin,
                date_end=end,
                orchestra_id=next(iter(orchestras)) if len(orchestras) == 1 else None,
                provenance=[link],
            )
