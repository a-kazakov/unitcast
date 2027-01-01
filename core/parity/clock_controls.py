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


def verify(source):
    rows = {
        i: (q, old, new, dict(q, text="9:00-ից մինչև 17:30"))
        for i, q, old, new in changes(
            source, lambda text, *_: arm_range.fullmatch(text)
        )
        if arm_range.fullmatch(q["text"])
        and old.get("answers")
        and new.get("error", {}).get("reason") == "InvalidNumber"
    }
    questions = [c for *_, c in rows.values()]
    oracle = answers("latest-jvm", questions)
    rust = answers("latest", questions)
    pairs = {}
    for (i, (q, old, new, _)), a, b in zip(rows.items(), oracle, rust, strict=True):
        if a.get("answers") and a == b and wrong_duration(q, old, new, a):
            pairs[i] = [q, old, new]
    save(WORK / "clock_pairs.json", pairs)


if __name__ == "__main__":
    verify(WORK / "results")
