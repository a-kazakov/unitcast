"""Check an incorrect additional target or an explicitly marked spelling against the single-language oracle."""

import gzip, json, re
from pathlib import Path
from case_alias import aliases


def english():
    with gzip.open("reference/0000000.gz") as data, open("queries.jsonl") as requests:
        return {json.loads(q)["text"]: json.loads(a) for q, a in zip(requests, data)}


controls = english()


def upper_only(q, a, b):
    if aliases.get(("es", "m")) != "1*nautical-mile^1":
        return
    if (
        not a["many_targets"]
        or b["many_targets"]
        or len(a["answers"]) != 2
        or b["answers"] != a["answers"][:1]
    ):
        return
    first, second = [ans["key"] for ans in a["answers"]]
    if (
        not first
        or second == first
        or first.replace("meter", "nautical-mile") != second
    ):
        return
    dropped = [x for x in a["readings"] if x not in b["readings"]]
    if len(dropped) != 1:
        return
    m = re.fullmatch(r"(\d+):(\d+):1\*meter\^1:default", dropped[0])
    if not m:
        return
    start, end = map(int, m.groups())
    raw = q.encode("utf-16-le")
    return raw[start * 2 : end * 2] == b"m\x00" and "→" in a["parsed"]["text"]


def correction(r, a, b):
    if set(r) != {"active", "text"} or len(r["active"]) != 2 or "en" not in r["active"]:
        return
    q = r["text"]
    expected = controls.get(q)
    if not expected or not b.get("answers") or not a.get("answers"):
        return
    if {
        **expected,
        "languages": a["languages"],
        "language_scores": a["language_scores"],
    } != b:
        return
    if "es" in r["active"] and upper_only(q, a, b):
        return "uppercase_target"
    first, second = r["active"]
    if second != "en":
        return
    old, new = a["parsed"]["text"], b["parsed"]["text"]
    if first in ("be", "kk", "ky", "mn", "ru", "uk"):
        if (q, old, new) in [
            ("5 Mbar", "5 millibars", "5 megabars"),
            ("10 rad", "10 rads", "10 radians"),
        ]:
            return "shared_unit_case"
    if first in ("da", "fil", "nb", "sv") and q == "$30/h for 30m in USD":
        if (
            old == "30 USD/hour ÷ 30 meters → USD/hour/meter"
            and new == "30 USD/hour × 30 minutes → USD"
        ):
            return "matched_hourly_rate"
    if (
        first == "sl"
        and q == "12 fl oz in ml"
        and old == "12 femtoliters → US fluid ounces + ml"
        and new == "12 US fluid ounces → ml"
    ):
        return "joined_fluid_unit"
