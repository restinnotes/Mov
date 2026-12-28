#!/usr/bin/env python3
"""Compare *actual client predictions* to independent release fixtures. Missing output is a failure."""

import argparse
import json
import sys
from pathlib import Path
from protocol import HERE


def evaluate(suite, predictions):
    gold = suite["cases"]
    ids = {c["id"] for c in gold}
    actual = {}
    errors = []
    for p in predictions:
        cid = p.get("id")
        if cid not in ids:
            errors.append([cid, "unknown test case"])
            continue
        if cid in actual:
            errors.append([cid, "duplicate prediction"])
            continue
        actual[cid] = p
    for c in gold:
        k = c["id"]
        if k not in actual:
            errors.append([k, "prediction missing"])
            continue
        p = actual[k]
        for field, expected in c.get("expect", {}).items():
            if field not in p:
                errors.append([k, field, "field missing"])
                continue
            got = p[field]
            if isinstance(expected, list):
                if not isinstance(got, list) or sorted(got) != sorted(expected):
                    errors.append([k, field, expected, got])
            elif expected != got:
                errors.append([k, field, expected, got])
        for field, deny in c.get("never", {}).items():
            if field not in p or not isinstance(p[field], list):
                errors.append([k, field, "required list missing"])
                continue
            bad = set(deny) & set(p[field])
            if bad:
                errors.append([k, field, "false positive", sorted(bad)])
    for group in suite["cluster_comparisons"]:
        a, b = group["ids"]
        left = actual.get(a, {}).get("cluster_id")
        right = actual.get(b, {}).get("cluster_id")
        if (
            not isinstance(left, str)
            or not left
            or not isinstance(right, str)
            or not right
            or (left == right) != group["same"]
        ):
            errors.append([a, b, "cluster equality", group["same"], left, right])
    return dict(
        cases=len(gold),
        predictions=len(actual),
        compared_pairs=len(suite["cluster_comparisons"]),
        passed=not errors,
        failures=errors,
    )


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--suite", default=HERE / "data" / "recognition-cases.json", type=Path)
    p.add_argument(
        "--inputs", action="store_true", help="write runnable inputs as NDJSON; do not score"
    )
    p.add_argument(
        "--predictions", type=Path, help="actual Android/parser results, one JSON object per line"
    )
    opts = p.parse_args()
    suite = json.loads(opts.suite.read_text(encoding="utf-8"))
    if opts.inputs:
        for c in suite["cases"]:
            print(json.dumps({"id": c["id"], **c["input"]}, ensure_ascii=False))
        return
    if not opts.predictions:
        p.error("predictions required; the catalog builder cannot self-certify the Android recognizer")
    rows = [
        json.loads(l) for l in opts.predictions.read_text(encoding="utf-8").splitlines() if l.strip()
    ]
    result = evaluate(suite, rows)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
