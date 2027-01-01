"""Check an unbroken group of hundreds and a half followed by a larger scale."""

from fractions import Fraction
from functools import cache
from pathlib import Path

LANGUAGES = Path(__file__).resolve().parents[1] / "data" / "language"


@cache
def words(language):
    values, decimals, halves = {}, set(), set()
    for line in (LANGUAGES / language / "words.txt").read_text().splitlines():
        key, _, entries = line.partition(": ")
        names = entries.split(", ")
        if key.startswith("number "):
            values.update(dict.fromkeys(names, Fraction(key.split()[1])))
        elif key == "decimals-after 1":
            decimals.update(names)
        elif key == "and-half":
            halves.update(names)
    return values, decimals, halves


@cache
def grouping(language):
    lines = (LANGUAGES / language / "calendar.txt").read_text().splitlines()
    symbol = next(line.split()[3] for line in lines if line.startswith("locale:"))
    return "\u00a0" if symbol == "_" else symbol


def render(result, text, group, value):
    shown = f"{value:,}".replace(",", group)
    segment = dict(
        source=dict(start=0, end=len(text)), printed=dict(start=0, end=len(shown))
    )
    copies = [
        dict(way="Number", text=str(value), shown=str(value), digits=0),
        dict(way="Formatted", text=shown, shown=shown, digits=0),
    ]
    answer = dict(
        result["answers"][0], number=shown, text=shown, label=shown, copies=copies
    )
    return dict(
        result,
        parsed=dict(text=shown, segments=[segment]),
        answers=[answer],
        history=text + "\t" + shown,
    )


def scale_phrase(req, old, new):
    text = req["text"]
    parts = text.split()
    if len(parts) != 4 or not parts[0].isascii() or not parts[0].isdigit():
        return False
    if "vi" not in req.get("active", ()) or len(old.get("answers", ())) != 1:
        return False
    digits, hundred, half, scale = parts
    values, decimals, halves = words("vi")
    if hundred not in decimals or half not in halves or len(digits) > 9:
        return False
    size, multiple = values.get(hundred), values.get(scale)
    if (
        not size
        or not multiple
        or multiple <= size
        or old["answers"][0]["kind"] != "Number"
    ):
        return False
    # The old reader split the group at an unwritten multiple before adding half.
    whole = int(digits) * size
    tail = whole % multiple
    before = whole - tail + (tail + size / 2) * multiple
    after = (whole + size / 2) * multiple
    if before == after or before.denominator != 1 or after.denominator != 1:
        return False
    group = grouping(req["format"])
    return old == render(old, text, group, int(before)) and new == render(
        old, text, group, int(after)
    )
