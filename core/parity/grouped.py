"""The JVM accepts the inner query alone and its own printed form when grouped."""

from pathlib import Path
import json, gzip, re
from decimal import Decimal, localcontext, ROUND_HALF_UP
from spoons import alternatives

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


def regional_rows(req, old, new):
    """Check the same independently evaluated formula with local secondary units."""
    if len(old) != len(new) or old[0] != new[0]:
        return False
    if alternatives(req, old, new):
        return True
    area = re.fullmatch(r"\(80 متر مربع بالقدم المربع\) / ([1-9][0-9]*)", req["text"])
    for before, row in zip(old, new, strict=True):
        if before == row:
            continue
        if row["key"] in ("month", "year") and before["label"].startswith(row["text"] + " ("):
            if dict(before, label=row["text"]) == row:
                continue
        if not area or before["key"] != "acre" or row["key"] != "feddan":
            return False
        with localcontext() as ctx:
            ctx.prec = 120
            ctx.rounding = ROUND_HALF_UP
            value = Decimal(80) / int(area[1]) / 4200
            rounded = value.quantize(Decimal(1).scaleb(value.adjusted() - 2))
            short = value.quantize(Decimal("1e-10"))
            precise = value.quantize(Decimal(1).scaleb(value.adjusted() - 99))
        if not (
            row["units"] == ["feddan"]
            and Decimal(row["number"].replace(",", ".")) == rounded
            and row["label"] == row["text"] == row["number"] + " فدان"
            and [v["text"] for v in row["copies"]] == [row["number"], row["text"]]
            and [Decimal(v["text"].replace(",", ".")) for v in row["precise"]]
            == ([precise] if short == rounded else [short, precise])
        ):
            return False
    return old != new


def grouped(r, a, b):
    if not b.get("answers"):
        return
    # A conversion lost inside parentheses also changes the dimension
    # of the quotient. Require an independent explicit rendering on the JVM.
    old_reason = a.get("error", {}).get("reason")
    if old_reason != "Syntax":
        if (
            old_reason not in (None, "IncompatibleUnits")
            or (a.get("answers") == b["answers"] and a.get("units") == b.get("units"))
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
    if z["answers"] != b["answers"] and regional_rows(r, z["answers"], b["answers"]):
        # The two standalone readings agreed, and the JVM also produced
        # the same grouped expression. Only secondary answer rows changed.
        return True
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
