"""Check an incorrect additional target or an explicitly marked spelling against the single-language oracle."""

import gzip, json
from pathlib import Path
from case_alias import aliases
from known import recorded_choice
from menu_fixes import correction as menu_correction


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
    # An unambiguous target can retain its original default reading.
    # Verify the spelling from its printed and source spans in both lines.
    before = a["parsed"]
    after = b["parsed"]
    if before["segments"][:-1] != after["segments"][:-1]:
        return
    if not before["segments"] or not after["segments"]:
        return
    old, new = before["segments"][-1], after["segments"][-1]
    if old["source"] != new["source"] or not q.isascii():
        return
    start, end = (old["source"][part] for part in ("start", "end"))
    left, right = (old["printed"][part] for part in ("start", "end"))
    if q[start:end] != "m" or before["text"][left:right] != "m":
        return
    if "→" not in before["text"][:left] or new["printed"]["start"] != left:
        return
    name = after["text"][left : new["printed"]["end"]]
    return name in ("meters", "meter") and after["text"] == (
        before["text"][:left] + name + before["text"][right:]
    )


def checked_target(req, expected, a, b):
    if not upper_only(req["text"], a, b):
        return
    # A compound in the Spanish vocabulary has one source span. Its
    # printed words must still agree with the English reference.
    if expected["parsed"]["text"] != b["parsed"]["text"]:
        return
    if [s["printed"] for s in expected["parsed"]["segments"]] != [
        s["printed"] for s in b["parsed"]["segments"]
    ]:
        return
    expected = dict(expected, parsed=b["parsed"])
    return expected == b or menu_correction(req, expected, b)


def scale_or_unit(req, expected, old, new):
    """The Azerbaijani word for a thousand also spells a time unit."""
    if req["active"] != ["az", "en"] or "min" not in req["text"]:
        return False
    if (
        not expected.get("answers")
        or old.get("answers") == new.get("answers")
        or not isinstance(expected.get("buttons"), list)
    ):
        return False
    # The spelling is shared in this pair. Localized button labels can
    # expand, but every key must remain in order. All values, units, copies,
    # history and scores must match the same single-language query.
    buttons = new.get("buttons")
    if not isinstance(buttons, list) or not all(b["text"].strip() for b in buttons):
        return False
    if [b["key"] for b in buttons] != [b["key"] for b in expected["buttons"]]:
        return False
    result = dict(expected, languages=[], language_scores="", buttons=buttons)
    return result == new if old.get("error") else recorded_choice(req, result, new)


def correction(r, a, b):
    if set(r) != {"active", "text"} or len(r["active"]) != 2 or "en" not in r["active"]:
        return
    q = r["text"]
    expected = controls.get(q)
    if not expected or not b.get("answers"):
        return
    if scale_or_unit(r, expected, a, b):
        return "scale_or_unit"
    if not a.get("answers"):
        return
    expected = dict(
        expected, languages=a["languages"], language_scores=a["language_scores"]
    )
    if "es" in r["active"] and checked_target(r, expected, a, b):
        return "uppercase_target"
    if expected != b:
        return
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
