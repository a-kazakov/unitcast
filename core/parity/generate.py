"""Make the same JSON requests for both engines."""

from sources import root, data, corpus, languages
import datetime as dt, json, re, random, sys, xml.etree.ElementTree as ET, collections

sections = open("sections.txt", "w")
examples = {}
for f in (root / "android/app/src/main/res").glob("values*/strings.xml"):
    xml = ET.parse(f)
    code = xml.findtext('string[@name="language"]')
    items = xml.findall('string-array[@name="examples"]/item')
    if items:
        examples[code] = [i.text.replace("\\'", "'").replace('\\"', '"') for i in items]
assert examples.keys() == languages.keys(), examples.keys() ^ languages.keys()
counter = collections.Counter()


def add(section, text, **kw):
    print(json.dumps(dict(text=text, **kw), ensure_ascii=False, separators=(",", ":")))
    print(section, file=sections)
    counter[section] += 1


# Reproduce java.util.Random.nextInt(bound), including rejection at the high end.
class Java:
    def __init__(self):
        self.seed = 20261230 ^ 0x5DEECE66D

    def rand(self, n):
        while True:
            self.seed = (self.seed * 0x5DEECE66D + 11) & ((1 << 48) - 1)
            b = self.seed >> 17
            if n & (n - 1) == 0:
                return b * n >> 31
            if b - b % n + n - 1 < 1 << 31:
                return b % n

    def pick(self, x):
        return x[self.rand(len(x))]


def soup():
    words = [
        w
        for line in corpus
        for w in re.findall(r"[0-9.,:]+|[^\W\d_]+|[^ \t\n\r\f\v]", line)
    ]
    j = Java()
    for i in range(20000):
        kind = j.rand(3)
        if kind == 0:
            yield " ".join(j.pick(words) for _ in range(1 + j.rand(9)))
        elif kind == 1:
            line = j.pick(corpus).split(" ")
            k = j.rand(len(line))
            line[k] = j.pick(words)
            yield " ".join(line)
        else:
            yield j.pick(corpus) + j.pick(
                [" ", " + ", " in ", " * ", " per ", " / ", " of "]
            ) + j.pick(corpus)
    j = Java()
    terms = [
        "today",
        "now",
        "Jan 31",
        "1 month",
        "0.5 month",
        "1/52 year",
        "2/7 months",
        "3 days",
        "1.5 years",
        "1 decade",
        "2 h",
        "2",
        "1/3",
        "20 eur",
        "5 usd/mo",
        "usd/year",
        "asin(1)",
        "(1 month + 3 days)",
        "(1 usd + 2 eur)/mo",
    ]
    for i in range(20000):
        yield "".join(
            j.pick(terms)
            + " "
            + j.pick(["+", "-", "*", "/", "in", "over", "per", "for"])
            + " "
            for _ in range(2 + j.rand(4))
        ) + j.pick(terms)


def long_queries():
    for n in (25, 100):
        yield " + ".join(["(1 + 2) of 3"] * n) + " in %"
        yield " of ".join(["1"] * n) + " in %"
        yield "(" + " + ".join(["1"] * n) + ") of 2 in %"
        yield " ".join(["today in Tokyo"] * n)
        yield " + ".join(["1 of 2"] * n) + " in %"
        yield " + ".join(["$3 each for 5 items"] * n)
        yield " + ".join(["5 m per min"] * n)
        yield " + ".join(["max 1,2"] * n)
        yield "average of " + ", ".join(["8 oz"] * n)
    for sign in [" + ", " * ", " / "]:
        yield sign.join(["8 oz"] * 100)
    yield " + ".join(["8 oz"] * 100) + " in cups"
    for extra in ["", " in cups"]:
        yield "max(" + ", ".join(["8 oz"] * 100) + ")" + extra
    yield "8 oz / 3 oz * " * 40 + "2"
    yield "5" + " in" * 120 + " 5"
    yield " ".join(["in"] * 120)
    for n in [120, 15]:
        yield "5 " + "/".join(["oz"] * n)
    yield "(" * 30 + "8 oz" + ")" * 30
    yield "(" * 400
    yield "(" * 40 + "5" + ")" * 40
    yield "5 km/" + "(" * 400
    for part, n in [
        ("- ", 400),
        ("2^", 400),
        ("2^-", 300),
        ("abs(", 200),
        ("between ", 400),
        ("10% of ", 200),
        ("10% of ", 30),
    ]:
        yield part * n + "5"
    for n in [8, 40]:
        yield "80" + " - 10%" * n
    for n in [8, 50]:
        yield "10% off " * n + "80"
    for n in [500, 501]:
        yield "+".join(["1"] * n)
    yield "9:00" + " + 1 min" * 300
    yield " x ".join(["7"] * 100) + " km"
    yield "1" + "!" * 500
    yield "1" + "!²" * 260
    yield "(" * 15 + "1" + ("!²" * 25 + ")") * 15
    yield "a" * 20001
    yield "q" * 20000
    yield "9" * 19000
    yield "5 km * 1e99999"
    yield " * ".join(["1e99999"] * 300) + " km"
    yield from ["1e100001", "1e99999999999", "5 km^99999999999"]
    yield "(5 km)^(" + " * ".join(["1e99999"] * 300) + ")"


def rate_suffixes():
    examples = [
        "$3.50/lb", "$12/lb", "20 mb/sec", "100 m/sec", "60 rev/sec",
        "30 kg/lb", "5 kg at $2/lb", "sin -30 deg",
    ]
    rows = (data / "corpus/corpus.jsonl").read_text().splitlines()
    for line in rows:
        if line.strip():
            row = json.loads(line)
            if row["domain"] in {"price per unit", "speed"}:
                examples.append(row["query"])
    for text in dict.fromkeys(examples):
        for suffix in [" - 10%", " + 8%", " - 2", " + 10", " 5"]:
            yield text + suffix


rng = random.Random(61)
for text in corpus:
    add("corpus", text)
for line in (data / "corpus/parity.txt").read_text().splitlines():
    if line.strip() and not line.startswith("#"):
        add("parity", line.split("|")[1].strip())
for f in sorted((root / "docs").glob("*.md")):
    for text in dict.fromkeys(re.findall(r"`([^`\n]+)`", f.read_text())):
        add("docs", text)
for text in soup():
    add("soup", text)
for text in long_queries():
    add("limits", text, active=["en", "ko", "de"])
for code, rows in languages.items():
    for active in [[code]] if code == "en" else [[code], ["en", code], [code, "en"]]:
        if len(active) > 1:
            for text in corpus:
                add("bilingual-corpus", text, active=active)
        if code != "en":
            for text in rows:
                add(
                    "language",
                    text,
                    active=active,
                    format=code,
                    zone="Europe/Luxembourg",
                    now="2026-12-30T18:00:00Z",
                )
    for text in examples[code]:
        add("app", text, active=[code], shown=code, format=code)
    for text in rows if code != "en" else []:
        add(
            "localized",
            text,
            active=[code],
            shown=code,
            format=code,
            zone="Europe/Luxembourg",
            now="2026-12-30T18:00:00Z",
        )
    for i in range(1334):
        query = rng.choice(rows)
        n = str(rng.randrange(0, 100000))
        if i % 5 == 0:
            query = "(" + query + ") / " + n
        elif i % 5 == 1:
            query = n + " + " + query
        elif i % 5 == 2:
            query = query + " " + rng.choice(rows)
        elif re.search(r"\d+", query):
            query = re.sub(r"\d+", n, query, 1)
        else:
            query = n + " " + query
        now = dt.datetime(2022, 1, 1, tzinfo=dt.timezone.utc) + dt.timedelta(
            seconds=rng.randrange(300000000)
        )
        last = int(now.timestamp() * 1000) - rng.randrange(900000000)
        history = "\n".join(
            f"{rng.randrange(1,18)}.0\t{last}\t{k}"
            for k in rng.sample(
                [
                    "meter",
                    "hour",
                    "USD",
                    "kilometer",
                    "ounce",
                    "fluid-ounce",
                    "day",
                    "EUR",
                    "second",
                    "pound",
                    "liter",
                ],
                rng.randrange(6),
            )
        )
        add(
            "generated",
            query,
            active=[code],
            shown=code,
            format=code if i % 3 else rng.choice(list(languages)),
            region=rng.choice(
                ["AU", "BR", "CA", "DE", "GB", "IN", "JP", "SG", "US", "ZA"]
            ),
            hourly=bool(i % 2),
            now=now.isoformat().replace("+00:00", "Z"),
            zone=rng.choice(
                [
                    "Europe/Luxembourg",
                    "Asia/Tokyo",
                    "America/Los_Angeles",
                    "Australia/Sydney",
                    "UTC",
                    "Asia/Kolkata",
                ]
            ),
            favourites=history,
            languages=f"2.0\t{last}\t{code}",
            copy=rng.randrange(4),
        )
for text in rate_suffixes():
    add("suffix", text)
sections.close()
print(counter, file=sys.stderr)
