"""The JVM accepts the inner query alone and its own printed form when grouped."""

from pathlib import Path
import json, gzip, re

root = Path.cwd()


def key(r):
    return json.dumps(r, sort_keys=True, ensure_ascii=False)


def build():
    edits = {
        i: x for i, z, x in map(json.loads, gzip.open(root / "grouped_edits.json.gz"))
    }
    controls = {}
    for i, r, x, y, z, req in map(json.loads, gzip.open(root / "grouped.json.gz")):
        m = re.fullmatch(r"\((.*)\) / (\d+)", r["text"])
        if (
            not m
            or not x.get("answers")
            or x["answers"] != y.get("answers")
            or x["parsed"]["text"] != y.get("parsed", {}).get("text")
        ):
            continue
        if req != {**r, "text": "(" + x["parsed"]["text"] + ") / " + m[2]} or not z.get(
            "answers"
        ):
            continue
        controls[key(r)] = (x, z, edits[i])
    return controls


controls = build()


def grouped(r, a, b):
    if not b.get("answers"):
        return
    # A conversion lost inside parentheses also changes the dimension
    # of the quotient. Require an independent explicit rendering on the JVM.
    old_reason = a.get("error", {}).get("reason")
    if old_reason != "Syntax":
        if (
            old_reason not in (None, "IncompatibleUnits")
            or a.get("answers") == b["answers"]
        ):
            return
        if not any(
            arrow in b["parsed"]["text"]
            and arrow not in a.get("parsed", {}).get("text", "")
            for arrow in ("→", "←")
        ):
            return
    check = controls.get(key(r))
    if not check:
        return
    x, z, edits = check
    if z["parsed"]["text"] != b["parsed"]["text"]:
        return
    predicted = {**z, "parsed": b["parsed"], "buttons": [k for k, e in edits]}
    for k, e in edits:
        if (
            not e.get("answers")
            or e["answers"][0]["key"] != k["key"]
            or not e["parsed"]["text"].startswith(b["parsed"]["text"] + " → ")
        ):
            return
        if not any(
            z["key"] == k["key"] and z["number"] == e["answers"][0]["number"]
            for z in b["answers"]
        ):
            return
    predicted["history"] = r["text"] + "\t" + "\t".join(z["history"].split("\t")[1:])
    if x["menus"] and not z["menus"]:
        predicted["menus"] = [
            {**m, "span": {k: v + 1 for k, v in m["span"].items()}} for m in x["menus"]
        ]
        predicted["readings"] = []
        for item in x["readings"]:
            l, h, rest = item.split(":", 2)
            predicted["readings"].append(f"{int(l)+1}:{int(h)+1}:{rest}")
        predicted["history"] += "\t" + "\t".join(predicted["readings"])
    if not all(
        0
        <= s["source"]["start"]
        < s["source"]["end"]
        <= len(r["text"].encode("utf-16-le")) // 2
        for s in b["parsed"]["segments"]
    ):
        return
    return predicted == b
