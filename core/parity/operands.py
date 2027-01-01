"""Controls use both engines, the exact two source rows and identical query context."""

import json, gzip
from pathlib import Path

root = Path.cwd()


def key(r):
    return json.dumps(r, sort_keys=True, ensure_ascii=False)


def build():
    idx = json.load(open(root / "operand_index.json"))
    a, b = [
        list(map(json.loads, gzip.open(root / ("operand-" + k + ".gz"))))
        for k in ("latest-jvm", "latest")
    ]
    q = list(map(json.loads, open(root / "operand_queries")))
    good = {}
    for r, j, mode in idx.values():
        left = q[j]
        right = q[j + 1]
        if any({**p, "text": r["text"]} != r for p in (left, right)):
            continue

        def valid(i):
            return (
                a[i].get("answers")
                and a[i]["answers"] == b[i].get("answers")
                and a[i]["parsed"]["text"] == b[i]["parsed"]["text"]
            )

        if not valid(j):
            continue
        if mode == "pair":
            if r["text"] != left["text"] + " " + right["text"] or not valid(j + 1):
                continue
        elif mode == "sum":
            if any(
                x[j + 1].get("error", {}).get("reason") != "IncompatibleUnits"
                for x in (a, b)
            ):
                continue
            if (
                right["text"]
                != r["text"].split(" + ", 1)[0] + " + (" + left["text"] + ")"
            ):
                continue
        good[key(r)] = mode
    return good


controls = build()


def rejected(r, old, new):
    if (
        set(old) != set(new)
        or set(old) != {"buttons", "error"}
        or old["buttons"] != new["buttons"]
    ):
        return
    mode = controls.get(key(r))
    if not mode:
        return
    text = r["text"].encode("utf-16-le")
    for x in (old, new):
        span = x["error"]["span"]
        if not 0 <= span["start"] < span["end"] <= len(text) // 2:
            return
        if not text[span["start"] * 2 : span["end"] * 2].decode("utf-16-le").strip():
            return
    reasons = [x["error"]["reason"] for x in (old, new)]
    if mode == "pair" and set(reasons) <= {
        "UnknownWord",
        "MissingOperator",
        "Syntax",
        "IncompatibleUnits",
    }:
        return "joined_queries"
    if (
        mode == "sum"
        and reasons == ["Incomplete", "IncompatibleUnits"]
        and old["error"]["span"]["end"] * 2 == len(text)
    ):
        return "complete_sum"
