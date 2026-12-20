"""Regenerate data/fold.json from OpenCC's Apache 2.0 TSCharacters dictionary."""

import json
import sys
from pathlib import Path


def generate(source):
    pairs = {}
    for line in source.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        a, _, b = line.partition("\t")
        value = b.split()[0]
        if len(a) == len(value) == 1 and a != value:
            pairs[a] = value
    return pairs


if __name__ == "__main__":
    print(
        json.dumps(
            generate(Path(sys.argv[1])), ensure_ascii=False, sort_keys=True, separators=(",", ":")
        )
    )
