"""Mov static catalog wire protocol v1. SHA-1 is only a partition function."""

import gzip
import hashlib
import io
import json
import math
import struct
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
FOLD = json.loads((HERE / "data" / "fold.json").read_text(encoding="utf-8"))


def norm(value):
    out = []
    for char in unicodedata.normalize("NFKD", value).lower():
        if unicodedata.category(char)[0] in "LN":
            out.append(FOLD.get(char, char))
    return "".join(out)


def canonical(obj):
    return json.dumps(obj, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()


def gzip_stable(data):
    buf = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", compresslevel=9, mtime=0, fileobj=buf) as gz:
        gz.write(data)
    return buf.getvalue()


def digest(key):
    return hashlib.sha1(key.encode("utf-8"), usedforsecurity=False).digest()


def bucket(kind, key):
    n = digest(key)[0]
    return f"{n & (63 if kind == 'work' else 255):02x}"


def probes(key, m, k):
    a, b = struct.unpack(">II", digest(key)[:8])
    return [(a + i * (b | 1)) % m for i in range(k)]


def bloom(keys, max_bytes=None):
    # A hard capacity limit must never silently discard a single name.
    keys = set(keys)
    return bloom_stream(iter(keys), len(keys), max_bytes)


def bloom_stream(keys, count, max_bytes=None):
    budget = max(128, math.ceil(count * 12 / 8))
    if max_bytes is not None:
        budget = min(budget, max_bytes - 12)
    if budget < 16:
        raise ValueError("not enough room for Bloom payload")
    bits = budget * 8
    k = min(7, max(1, round(bits / max(1, count) * math.log(2))))
    out = bytearray(budget)
    for key in keys:
        for i in probes(key, bits, k):
            out[i // 8] |= 1 << (i % 8)
    return struct.pack(">4sII", b"MVB1", bits, k) + out


def contains(blob, key):
    magic, bits, k = struct.unpack(">4sII", blob[:12])
    if magic != b"MVB1" or bits <= 0 or len(blob) != 12 + math.ceil(bits / 8) or not 1 <= k <= 7:
        raise ValueError("invalid Bloom header")
    return all(blob[12 + i // 8] & 1 << (i % 8) for i in probes(key, bits, k))


def work_alias(composer_id, catalog):
    return norm(composer_id + "|" + catalog)
