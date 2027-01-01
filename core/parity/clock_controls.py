"""Validate malformed clocks with the same place names or complete endpoints.
A corrected hour in identical context must make the sentence readable by
both engines. Preserve the complete malformed pair and the two control results.
"""

import re, sys
from control_data import WORK, changes, answers, save
from decimal import Decimal, ROUND_HALF_UP
from datetime import datetime
from zoneinfo import ZoneInfo

# Here the source says "from [oversized hour]:00 to 17:30".
# The reference treats the hour as a count of minutes from the present.
arm_range = re.compile(r"([1-9]\d{2,5}):00-ից մինչև 17:30")


def wrong_duration(req, reference, actual, control):
    m = arm_range.fullmatch(req["text"])
    if not m or req["active"] != ["hy"] or req["shown"] != "hy":
        return False
    if control["parsed"]["text"] not in ("5:30 PM − 9:00 AM", "17:30 − 9:00"):
        return False
    amount = control["answers"][0]
    if amount["key"] != "hour" or amount["number"].replace(",", ".") != "8.5":
        return False
    if actual["error"] != {
        "reason": "InvalidNumber",
        "span": {"start": 0, "end": len(m[1]) + 3},
    }:
        return False
    line = reference["parsed"]["text"].replace(",", "").replace("\xa0", "")
    if " − (" not in line or not line.endswith(" + " + m[1] + " րոպե)"):
        return False
    moment = datetime.fromisoformat(req["now"]).astimezone(ZoneInfo(req["zone"]))
    delta = (
        int((moment.replace(hour=17, minute=30, second=0) - moment).total_seconds())
        - int(m[1]) * 60
    )
    old = reference["answers"][0]
    unit = {"minute": 60, "hour": 3600}[old["key"]]
    value = (Decimal(delta) / unit).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
    number = (
        old["number"]
        .replace("−", "-")
        .replace("\xa0", "")
        .replace(",", "." if "." not in old["number"] else "")
    )
    return Decimal(number) == value


hour_field = re.compile(r"(?<![\d.])([1-9]\d{2,5}):([0-5]\d)(?![:\d])")
disputed = {"MissingOperator", "Syntax", "Incomplete", "UnknownWord"}


def repair(q, old, new):
    if set(new) != {"buttons", "error"} or new["error"]["reason"] != "InvalidNumber":
        return
    if set(old) == {"buttons", "error"}:
        if old["buttons"] != new["buttons"] or old["error"]["reason"] not in disputed:
            return
    elif not old.get("answers") or not arm_range.fullmatch(q["text"]):
        return
    matches = list(hour_field.finditer(q["text"]))
    if len(matches) != 1:
        return
    match = matches[0]
    span = new["error"]["span"]
    text = (
        q["text"]
        .encode("utf-16-le")[2 * span["start"] : 2 * span["end"]]
        .decode("utf-16-le")
    )
    if match[0] not in text:
        return
    return dict(q, text=q["text"][: match.start(1)] + "9" + q["text"][match.end(1) :])


def verify(source):
    def useful(text, kind, fields):
        return kind.endswith("/InvalidNumber") and hour_field.search(text)

    rows = {}
    for i, q, old, new in changes(source, useful):
        control = repair(q, old, new)
        if control:
            rows[i] = (q, old, new, control)

    questions = [c for *_, c in rows.values()]
    oracle = answers("latest-jvm", questions)
    rust = answers("latest", questions)
    controls = {}
    pairs = {}
    for (i, (q, old, new, c)), a, b in zip(rows.items(), oracle, rust, strict=True):
        if not a.get("answers") or not b.get("answers"):
            continue
        # For unknown and unfinished phrases the question is whether both
        # engines identify the same complete expression once the hour is valid.
        if (
            a["parsed"]["text"] != b["parsed"]["text"]
            or a["answers"][0] != b["answers"][0]
        ):
            continue
        if old.get("answers"):
            if not wrong_duration(q, old, new, a):
                continue
        elif old["error"]["reason"] in ("MissingOperator", "Syntax") and a != b:
            continue
        controls[i] = [q, c, a, b]
        pairs[i] = [q, old, new]
    print("verified", len(pairs), "of", len(rows), "clock controls")
    save(WORK / "clock_controls.json", controls)
    save(WORK / "clock_pairs.json", pairs)


if __name__ == "__main__":
    verify(sys.argv[1] if len(sys.argv) > 1 else "results")
