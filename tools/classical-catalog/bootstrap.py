#!/usr/bin/env python3
"""Rebuild the plaintext Android bootstrap from the same checked-in seed as L3; no network."""
import argparse
from collections import defaultdict
from contextlib import closing
import json
from pathlib import Path
import sqlite3

from catalog import Catalog
from protocol import HERE, bloom, canonical
import seed

ASSETS = HERE.parents[1] / "app/src/main/assets/classical/v1"
BUDGET = 1_000_000


def payload():
    # Use exactly the static builder's normalization, alias collisions and same-as rules.
    with closing(sqlite3.connect(":memory:")) as conn:
        db = Catalog(conn)
        for src, dst in json.loads((HERE / "data/same-as.json").read_bytes()).items():
            db.link(src, dst)
        for row in seed.rows():
            db.put(row)
        db.create_aliases()
        doc = dict(alias=defaultdict(list), composer={}, performer={}, work={}, recording=defaultdict(list))
        for key, kind, ident in conn.execute("SELECT a,kind,id FROM refs ORDER BY a,kind,id"):
            doc["alias"][key].append(dict(id=ident, kind=kind))
        for kind, ident, work, data in conn.execute("SELECT kind,k,k2,data FROM rows ORDER BY kind,k,k2"):
            row = json.loads(data)
            # Full source metadata stays in the static catalog + reviewed TSVs. Do not
            # duplicate raw alias text and URLs in every APK row: alias index is authoritative.
            for k in ("aliases", "provenance"):
                row.pop(k, None)
            if kind == "recording":
                doc[kind][work].append(row)
            else:
                doc[kind][ident] = row
    out = {"bootstrap.json": canonical(doc), "bloom.bin": bloom(doc["alias"])}
    if sum(map(len, out.values())) >= BUDGET:
        raise ValueError("APK bootstrap exceeds the one-million-byte uncompressed budget")
    return out


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--out", type=Path, default=ASSETS)
    p.add_argument("--check", action="store_true", help="compare to version-controlled assets without writing")
    args = p.parse_args()
    blobs = payload()
    if args.check:
        dirty = [name for name, b in blobs.items() if not (args.out / name).is_file()
                 or (args.out / name).read_bytes() != b]
        if dirty:
            p.exit(1, "Stale assets (run python bootstrap.py): " + ", ".join(dirty) + "\n")
    else:
        args.out.mkdir(parents=True, exist_ok=True)
        for name, data in blobs.items():
            (args.out / name).write_bytes(data)
    print(" · ".join(f"{k}: {len(b):,} B" for k, b in blobs.items()))


if __name__ == "__main__":
    main()
