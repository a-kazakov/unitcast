"""Verify changed calculations when two unrelated language examples are joined."""

from fractions import Fraction as F
import re

from rate_chains import RATES
from temporal import SECONDS, amount, combined


def exchange(rows, usd):
    keys = [row["key"] for row in rows]
    return len(set(keys)) == len(keys) and all(
        code and code.lower() in RATES and amount(row, usd * RATES[code.lower()])
        for code, row in zip(keys, rows, strict=True)
    )


def repeated_destination(old, new):
    """A repeated generic destination need not hide other matching currencies."""
    if not old.get("answers") or old["many_targets"] or not new["many_targets"]:
        return False
    if old["answers"] != new["answers"][:1] or new["parsed"] != old["parsed"]:
        return False
    if len(old["readings"]) != 2 or old["readings"][:1] != new["readings"]:
        return False
    a, b = old["readings"]
    if a.split(":", 2)[-1] != b.split(":", 2)[-1]:
        return False
    line = old["parsed"]["text"]
    match = re.fullmatch(r"(\d{1,3}(?:[.,\s]\d{3})+|\d+) ([A-Z]{3}) → ([A-Z]{3})", line)
    if not match or match[2].lower() not in RATES:
        return False
    value = int(re.sub(r"\D", "", match[1]))
    return exchange(new["answers"], value / RATES[match[2].lower()])


POUND = F("0.45359237")
WEIGHTS = {
    "kilogram": 1, "pound": POUND, "stone": 14 * POUND, "ounce": POUND / 16,
    "short-ton": 2000 * POUND, "tonne": 1000,
    "gram": F(1, 1000), "milligram": F(1, 10**6), "microgram": F(1, 10**9),
}


def weights(rows, kg):
    for row in rows:
        if row["kind"] == "Combined":
            if not combined(row):
                return False
            large, small = row["units"][:2]
            whole, rest = divmod(kg, WEIGHTS[large])
            text = row["number"]
            a, b = [text[s["start"]:s["end"]].replace(",", ".") for s in row["numbers"]]
            if F(a) != whole or abs(F(b) - rest / WEIGHTS[small]) > F(1, 200):
                return False
        elif row["key"] not in WEIGHTS or not amount(row, kg / WEIGHTS[row["key"]]):
            return False
    return True


def joined_values(req, old, new):
    if not new.get("answers"):
        return False
    rows = new["answers"]
    line = new["parsed"]["text"]
    text = req["text"]
    if new["history"].split("\t")[:2] != [text, rows[0]["label"]]:
        return False
    if text.startswith("(6 liitrit 100 km kohta) / "):
        # The named consumption unit is already displayed. Omit its duplicate
        # quotient in litres per kilometre while retaining all other answers.
        before = old.get("answers", [])
        return (
            len(before) == 4 and before[:-1] == rows and before[-1]["key"] == "liter/kilometer"
            and new["units"] == ["liter-per-100-km"]
        )
    if line == "6 liitrit 100 kilomeetri kohta ÷ 2 nädalat":
        return rows[0]["key"] == "liter-per-100-km/week" and all(
            row["key"].startswith("liter-per-100-km/")
            and amount(row, F(6, 2 * SECONDS["week"]) * SECONDS[row["key"].split("/")[1]])
            for row in rows
        )
    if line == "70 කිලෝග්‍රෑම් + 80 රාත්තල් + (20%) අවුන්ස":
        return weights(rows, 70 + 80 * POUND + F(20, 100) * POUND / 16)
    hours = 8 + F(20, 100) / 60
    if line == "15 USD/ساعت × (500 × (8 ساعت + (20%) دقیقه))":
        return exchange(rows, 15 * 500 * hours)
    simple = {
        "(1 pund + (10%) ounces) ÷ 200 DKK → gram/DKK":
            ("gram/DKK", (POUND + POUND / 160) * 1000 / 200),
        "60 کیلومتر ÷ 5 تن ← کیلومتر/تن": ("kilometer/tonne", F(60, 5)),
        "150 ZAR/ihora × (8 amahora + (20%) imizuzu) ÷ 80 ZAR": (None, 150 * hours / 80),
    }
    if line in simple:
        key, value = simple[line]
        return len(rows) == 1 and rows[0]["key"] == key and amount(rows[0], value)
    return repeated_destination(old, new)
