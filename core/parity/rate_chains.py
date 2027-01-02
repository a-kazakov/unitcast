"""Check the arithmetic of the printed reading of an ambiguous generated rate chain."""

from collections import Counter
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from fractions import Fraction as F
import json
import re
import os
import subprocess
import sys
from pathlib import Path
from zoneinfo import ZoneInfo

from sources import data

# Only the small grammar used by generate.soup. A duration printed as a
# multiple of days must retain its count, including both sides of a fraction.
START = datetime(2026, 12, 30, 5, 36, tzinfo=timezone.utc)
NOW = "December 29, 2026, 9:36 pm Pacific"
TERMS = {
    "2": "2",
    "1/3": "1 3",
    "2 h": "2 hours",
    "3 days": "3 days",
    "1/52 year": "1 52 365 days",
    "1.5 years": "1.5 365 days",
    "1 decade": "3650 days",
    "1 month": "30 days",
    "0.5 month": "0.5 30 days",
    "2/7 months": "2 7 30 days",
    "(1 month + 3 days)": "30 days 3 days",
    "20 eur": "20 EUR",
    "5 usd/mo": "5 USD 30 days",
    "usd/year": "USD 365 days",
    "(1 usd + 2 eur)/mo": "1 USD 2 EUR 30 days",
    "asin(1)": "asin 1",
    "now": NOW,
    "today": "today",
    "Jan 31": "Jan 31",
}
TERM = "(?:" + "|".join(map(re.escape, sorted(TERMS, key=len, reverse=True))) + ")"
CHAIN = re.compile(TERM + r"(?: (?:[-+*/]|in|over|per|for) " + TERM + r"){2,5}")
PI = F(
    "3.141592653589793238462643383279502884197169399375105820974944592307816406286208998628034825342117067982148086513"
)
RATES = json.loads(
    (data / "corpus/rates-usd.json").read_text(), parse_float=F, parse_int=F
)["usd"]

# Compute in days, US dollars and radians. Track the exponents separately
# to detect a wrong dimension even if the numeral happens to agree.
UNITS = {
    code: (1 / RATES[code.lower()], 0, 1, 0)
    for code in ("USD", "EUR", "JPY", "GBP", "CNY")
}
for name, n in {
    "day": 1,
    "week": 7,
    "month": 30,
    "year": 365,
    "decade": 3650,
    "hour": F(1, 24),
    "minute": F(1, 1440),
    "second": F(1, 86400),
    "millisecond": F(1, 86400000),
    "microsecond": F(1, 86400000000),
    "nanosecond": F(1, 86400000000000),
}.items():
    UNITS[name] = (F(n), 1, 0, 0)
for name, n in {
    "radian": 1,
    "degree": PI / 180,
    "arcminute": PI / 10800,
    "arcsecond": PI / 648000,
    "turn": 2 * PI,
    "revolution": 2 * PI,
}.items():
    UNITS[name] = (F(n), 0, 0, 1)
for i, prefix in enumerate(("", "kilo", "mega", "giga")):
    UNITS[prefix + "hertz"] = (F(86400 * 1000**i), -1, 0, 0)


def combine(a, op, b):
    if op == "→":
        if a[1:3] == b[1:3]:
            return a
        a = combine((F(1), 0, 0, 0), "÷", a)
        if a[1:3] == b[1:3]:
            return a
        raise ValueError
    if op in ("+", "−"):
        if a[1:3] != b[1:3]:
            raise ValueError
        return (a[0] + (b[0] if op == "+" else -b[0]), *a[1:])
    sign = -1 if op in ("÷", "/") else 1
    return (a[0] * b[0] ** sign, *(x + sign * y for x, y in zip(a[1:], b[1:])))


def calculate(line):
    # A unit slash binds inside a quantity. Ordinary division has the
    # same precedence as multiplication, including a converted ratio.
    precedence = {"→": 0, "+": 1, "−": 1, "×": 2, "÷": 2, "/": 3}
    stream = iter(re.findall(r"asin\(1\)|[0-9.]+|[A-Za-z]+|\S", line))
    token = next(stream)

    def take():
        nonlocal token
        before, token = token, next(stream, None)
        return before

    def read(minimum):
        name = take()
        if name == "(":
            result = read(0)
            if take() != ")":
                raise ValueError
        elif name == "asin(1)":
            result = (PI / 2, 0, 0, 1)
        elif name in UNITS:
            result = UNITS[name]
        else:
            result = (F(name), 0, 0, 0)
        if token in ("days", "hours", "EUR", "USD"):
            result = combine(result, "×", UNITS[take().rstrip("s")])
        while precedence.get(token, -1) >= minimum:
            op = take()
            result = combine(result, op, read(precedence[op] + 1))
        return result

    value = read(0)
    if token is not None:
        raise ValueError
    return value


def decimal(text):
    return Decimal(text.replace(",", "").replace("−", "-"))


def rounded(value, text):
    shown = decimal(text)
    return abs(value - F(shown)) <= F(10) ** shown.as_tuple().exponent / 2


def correct(value, answer, angular):
    text = answer["text"]
    if answer["kind"] == "Combined":
        total = 0
        for name, part in zip(answer["units"], answer["numbers"]):
            scale = UNITS[name][0]
            total += abs(F(decimal(text[part["start"] : part["end"]]))) * scale
        return abs(total - abs(value[0])) <= scale / 200
    if answer["kind"] not in ("Number", "Quantity"):
        return False
    target = (F(1), 0, 0, 0)
    key = answer["key"] or ""
    for op, name, power in re.findall(r"([*/]?)([a-zA-Z]+)(?:\^(\d+))?", key):
        for _ in range(int(power or "1")):
            target = combine(target, op, UNITS[name])
    if target[1:3] != value[1:3]:
        return False
    amount = value[0] / target[0]
    if angular and "hertz" in key:
        amount /= (2 * PI) ** value[3]
    number, unit = answer["number"], answer["unit"]
    if text not in (number + unit, number + " " + unit) or not rounded(amount, number):
        return False
    for item in answer["copies"] + answer["precise"]:
        if item["way"] == "Exact":
            exact = item["text"]
            coefficient = re.sub(r"^π", "1π", exact).replace("π", "")
            if F(coefficient) * (PI if "π" in exact else 1) != amount:
                return False
        elif item["way"] in ("Number", "Decimals", "Precise"):
            if not rounded(amount, item["text"]):
                return False
    return True


def timestamp(value, answers):
    when = START + timedelta(seconds=int(value[0] * 86400))

    def clock(zone, suffix):
        return (
            when.astimezone(zone)
            .strftime("%B %-d, %Y, %-I:%M:%S %p")
            .replace("PM", "pm")
            .replace("AM", "am")
            + " "
            + suffix
        )

    return [a["text"] for a in answers] == [
        clock(ZoneInfo("America/Los_Angeles"), "Pacific"),
        clock(timezone.utc, "UTC"),
        f"in {float(value[0]):,.2f} days",
        f"in {float(value[0]/365):.2f} yr",
        str(int(when.timestamp())),
    ]


def rate_chain(req, new):
    text = req["text"]
    if (
        set(req) != {"text"}
        or not CHAIN.fullmatch(text)
        or not re.search(" (?:over|for) ", text)
    ):
        return False
    if "error" in new:
        return False
    line = new["parsed"]["text"]

    def inventory(s):
        return Counter(re.findall(r"\d+(?:\.\d+)?|[a-zA-Z]+", s))

    expected = inventory(" ".join(TERMS[t] for t in re.findall(TERM, text)))
    printed = inventory(line.replace(" → radians", ""))
    if not expected <= printed or not printed - expected <= Counter(
        {"1": text.count("usd/year")}
    ):
        return False
    answers = new["answers"]
    if not answers or new["history"].split("\t")[:2] != [text, answers[0]["label"]]:
        return False
    try:
        if line.startswith(NOW + " + "):
            return timestamp(calculate(line.removeprefix(NOW + " + ")), answers)
        value = calculate(line.replace(" → radians", ""))
        angular = any(a["key"] == "revolution/minute" for a in answers)
        return all(correct(value, a, angular) for a in answers)
    except (KeyError, ValueError, ArithmeticError, TypeError):
        return False


if __name__ == "__main__":
    queries = [{"text": q} for q in Path(__file__).with_name("rates.txt").read_text().splitlines()]
    result = subprocess.run(
        sys.argv[1:] or ["cargo", "run", "--locked", "-q", "-p", "unitcast-replay"],
        env=dict(os.environ, RATES=str(data / "corpus/rates-usd.json")),
        input="".join(json.dumps(q) + "\n" for q in queries),
        stdout=subprocess.PIPE,
        text=True,
        check=True,
    )
    failures = 0
    for req, row in zip(queries, result.stdout.splitlines(), strict=True):
        answer = json.loads(row)
        if not rate_chain(req, answer):
            failures += 1
            print(req["text"], answer.get("parsed", {}).get("text"), answer.get("error"))
    print(f"{len(queries)} chains, {failures} failures")
    sys.exit(bool(failures))
