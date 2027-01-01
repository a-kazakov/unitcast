"""Prove each removed combined row is exactly the case-swapped variant."""

import json, gzip
from pathlib import Path
from known import without
from shared_symbols import shared


def key(r):
    return json.dumps(r, sort_keys=True, ensure_ascii=False)


def build():
    controls = {}
    for line in gzip.open(Path.cwd() / "mixed_mm.json.gz"):
        q, a = json.loads(line)
        picks = q.pop("picks")
        if picks != ["22:24:1*megameter^1"] or not a.get("answers"):
            continue
        if (
            "22:24:1*megameter^1:default" not in a["readings"]
            or a["answers"][1]["key"] != "megameter"
        ):
            continue
        controls[key(q)] = a["answers"][0]
    return controls


proof = build()


def extra_target(r, a, b):
    if (
        r["text"] != "55 gal / 1000 ft^2 in mm"
        or not a.get("answers")
        or not b.get("answers")
    ):
        return
    if len(a["answers"]) != 3 or a["answers"][2] != proof.get(key(r)):
        return
    if a["answers"][:2] != b["answers"] or b["answers"][1]["key"] != "millimeter":
        return
    x, y = a["parsed"], b["parsed"]
    if x["segments"][:-1] != y["segments"][:-1]:
        return
    for o, end in [(x, "mm"), (y, "millimeters")]:
        source = o["segments"][-1]
        start = len(o["text"]) - len(end)
        if source != {
            "source": {"start": 22, "end": 24},
            "printed": {"start": start, "end": len(o["text"])},
        }:
            return
    if not x["text"].endswith(" + mm") or x["text"][:-2] + "millimeters" != y["text"]:
        return
    if (
        a["readings"] != b["readings"] + ["22:24:1*millimeter^1:default"]
        or a["history"] != b["history"] + "\t22:24:1*millimeter^1:default"
    ):
        return
    restored = {**a, **{k: b[k] for k in ("answers", "parsed", "readings", "history")}}
    return restored == b or shared(r, restored, b)
