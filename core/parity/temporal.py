"""Independent arithmetic for joined duration and percentage questions."""

from decimal import Decimal, localcontext
from fractions import Fraction as F
import re

SECONDS = {
    "hour": 3600, "minute": 60, None: None, "second": 1,
    "day": 86400, "week": 7 * 86400, "month": 30 * 86400, "year": 365 * 86400,
    "millisecond": F(1, 1000), "microsecond": F(1, 10**6), "nanosecond": F(1, 10**9),
}

# The displayed interpretation supplies the components. A percentage of
# a minute is a fraction of 60 seconds. Both clock ranges last eight hours.
READINGS = {
    "3 ሰዓት 20% ከ500": (
        "3 ሰዓቶች + (20%) ደቂቃዎች + 500 ሰከንዶች",
        3 * 3600 + 60 * F(20, 100) + 500, SECONDS,
    ),
    "3 ሰዓት 20 ከ80 ስንት በመቶ ነው": (
        "3 ሰዓቶች + 20 ደቂቃዎች + (80%) ደቂቃዎች",
        3 * 3600 + 20 * 60 + 60 * F(80, 100), SECONDS,
    ),
    "9 থেকে 17 পর্যন্ত ৫ সপ্তাহে কত দিন": (
        "(17:00 − 9:00) ÷ 5 সপ্তাহ → দিন/সপ্তাহ",
        F(17 - 9, 24 * 5), {"day/week": 1},
    ),
    "সকাল ৯টা থেকে বিকেল ৫টা পর্যন্ত মাসে কত দিন": (
        "(17:00 − 9:00)/30 দিন → দিন/30 দিন",
        F(17 - 9, 24), {"day/month": 1},
    ),
}


def combined(row):
    plain = re.sub(r"(?<=\d)[.,\s](?=\d{3}\D|\d{3}$)", "", row["text"])
    return (
        row["key"] is None
        and row["text"] == row["number"]
        and all(c["text"] == (plain if c["way"] == "WithUnits" else row["text"]) for c in row["copies"])
    )


def amount(row, ratio):
    """Compare the displayed value and every numeric copy with a rational."""
    with localcontext() as context:
        context.prec = 100
        count = Decimal(ratio.numerator) / ratio.denominator
    plain = row["copies"][0]["text"]
    number = row["number"]
    if plain != number:
        match = re.fullmatch(r"(\d+)([.,]\d+)?", plain)
        if not match:
            return False
        whole, fraction = match.groups()
        if not any(number == f"{int(whole):,}".replace(",", mark) + (fraction or "")
                   for mark in ".,\u00a0"):
            return False
    if row["text"] != (number + " " + row["unit"]).rstrip():
        return False
    copies = {"Number": plain, "Formatted": row["text"], "Exact": str(ratio),
              "WithUnits": plain + " " + row["unit"]}
    if any(c["text"] != copies.get(c["way"]) for c in row["copies"]):
        return False
    printed = Decimal(plain.replace(",", "."))
    if len(printed.as_tuple().digits) > 100:
        return False
    # A rounded row must retain the original value to full copy precision.
    if printed != count:
        if abs(F(printed) - ratio) > F(10) ** printed.as_tuple().exponent / 2:
            return False
        if not row["precise"] or row["precise"][-1]["way"] != "Precise":
            return False
    for item in row["precise"]:
        expected = round(count, 10) if item["way"] == "Decimals" else count
        if Decimal(item["text"].replace(",", ".")) != expected:
            return False
    return not row["exact"] or row["exact"]["number"] == str(ratio)


def temporal(req, old, new):
    rows = new.get("answers")
    if not rows:
        return False
    text, line = req["text"], new["parsed"]["text"]
    if new["history"].split("\t")[:2] != [text, rows[0]["text"]]:
        return False
    if match := re.fullmatch(r"([1-9][0-9]{4})年1月15日", text):
        # Outside the range of civil years, the printed line explicitly
        # counts intervals of 365 days, one month and fifteen days.
        years = int(match[1])
        if re.sub(r"[.,\s]", "", line) != f"{years}×365天+30天+15天":
            return False
        value = F((years * 365 + 30 + 15) * 86400)
        units = SECONDS
    elif text in READINGS:
        expected, value, units = READINGS[text]
        if line != expected:
            return False
    else:
        return False
    if set(units) != {a["key"] for a in rows} or len(rows) != len(units):
        return False
    for row in rows:
        if row["kind"] == "Combined":
            if not combined(row):
                return False
            if row["units"][:2] == ["week", "day"]:
                w, d = divmod(value / 86400, 7)
                if row["copies"][0]["text"] != f"{w}周{d}天":
                    return False
            else:
                h, rest = divmod(value, 3600)
                m, s = divmod(rest, 60)
                if row["text"] != f"{h} ሰዓ {m} ደቂ {s} ሰከ":
                    return False
        elif not amount(row, value / units[row["key"]]):
            return False
    return True
