from pathlib import Path
import json, re

spec = json.loads(Path(__file__).with_name("equalities.json").read_text())


def without(row, *fields):
    return {k: v for k, v in row.items() if k not in fields}


def scores(row, key):
    return sorted(row.get(key, "").splitlines())


def rejection(req, old, new, section=None):
    if (
        set(old) != set(new)
        or set(old) != {"buttons", "error"}
        or old["buttons"] != new["buttons"]
    ):
        return
    errs = [a["error"] for a in (old, new)]
    if any(set(a) != {"reason", "span"} for a in errs):
        return
    text = req["text"].encode("utf-16-le")
    for a in errs:
        x, y = a["span"]["start"], a["span"]["end"]
        if not 0 <= x < y <= len(text) // 2:
            return
        try:
            w = text[2 * x : 2 * y].decode("utf-16-le")
        except UnicodeDecodeError:
            return
        if not w.strip():
            return
    reasons = {a["reason"] for a in errs}
    if reasons <= {"Syntax", "MissingOperator"}:
        return "grammar_location"
    if (
        section in ("generated", "soup")
        and "IncompatibleUnits" in reasons
        and reasons & {"MissingOperator", "Syntax"}
        and len(re.findall(r"\w+|[^\w\s]", req["text"])) >= 3
        and not req["text"].rstrip().endswith(("+", "-", "*", "/", "^", "("))
        and req["text"].count("(") == req["text"].count(")")
    ):
        return "malformed_composite"
    if reasons == {"IncompatibleUnits"}:
        return "incompatibility_location"
    if reasons == {"UnknownWord"} and all(
        a["span"]["start"] == errs[0]["span"]["start"] for a in errs
    ):
        return "unknown_extent"


def lang_order(req, old, new):
    a, b = old.get("languages"), new.get("languages")
    if a is None or b is None or a == b or sorted(a) != sorted(b):
        return False
    if scores(old, "language_scores") != scores(new, "language_scores"):
        return False
    return without(old, "languages", "language_scores") == without(
        new, "languages", "language_scores"
    )


def shared(req, old, new):
    active = req.get("active", [])
    if (
        len(active) != 2
        or "en" not in active
        or "languages" not in old
        or "languages" not in new
    ):
        return False
    if not re.search(
        r"(?<![^\W\d_])(?:mph|mpg|psi|deg|knots|[kMGT]?bps|mi|nmi|kt|kts)(?![^\W\d_])",
        req["text"],
        re.I,
    ):
        return False
    if (
        req.get("languages")
        or req.get("picks")
        or set(old["languages"]) - set(new["languages"]) != {"en"}
        or "en" in new["languages"]
    ):
        return False
    if sorted(new["languages"] + ["en"]) != sorted(old["languages"]):
        return False
    if scores(old, "language_scores") != sorted(
        scores(new, "language_scores") + ["1.0\t1798608960000\ten"]
    ):
        return False
    return without(old, "languages", "language_scores") == without(
        new, "languages", "language_scores"
    )


def prefix(req, old, new):
    # A fully specified target loses ONLY the prefix substitutions based on a changed letter case.
    if (
        not old.get("many_targets")
        or new.get("many_targets") != False
        or len(new["answers"]) != 1
        or len(old["answers"]) < 2
    ):
        return False
    if old["answers"][0] != new["answers"][0]:
        return False
    keep = [
        "answers",
        "many_targets",
        "parsed",
        "readings",
        "history",
        "units",
        "scores",
    ]
    if without(old, *keep) != without(new, *keep):
        return False
    if req.get("favourites") or req.get("picks") or "copy" in req:
        return False
    key = new["answers"][0]["key"]
    if not key:
        return False
    if new["units"] != list(dict.fromkeys(old["units"] + [key])):
        return False
    extra = [] if key in old["units"] else [f"1.0\t1798608960000\t{key}"]
    if sorted(scores(old, "scores") + extra) != scores(new, "scores"):
        return False
    dropped = [r for r in old["readings"] if r not in new["readings"]]
    if (
        not dropped
        or [r for r in old["readings"] if r not in dropped] != new["readings"]
    ):
        return False
    if old["history"].split("\t") != old["history"].split("\t")[:2] + old["readings"]:
        return False
    if new["history"].split("\t") != old["history"].split("\t")[:2] + new["readings"]:
        return False
    a, b = old["parsed"], new["parsed"]
    if len(a["segments"]) != len(b["segments"]):
        return False

    def mark(text, segments):
        raw = text.encode("utf-16-le")
        for s in reversed(segments):
            raw = raw[: 2 * s["start"]] + b"#\x00" + raw[2 * s["end"] :]
        return raw

    if [s["source"] for s in a["segments"]] != [s["source"] for s in b["segments"]]:
        return False
    allowed = {key}
    spans = []
    for r in dropped:
        m = re.fullmatch(r"(\d+):(\d+):1\*((milli|mega|pico|peta)[-\w]+)\^1:default", r)
        if not m:
            return False
        x, y, id, pre = m.groups()
        token = (
            req["text"].encode("utf-16-le")[2 * int(x) : 2 * int(y)].decode("utf-16-le")
        )
        other, symbol = {
            "milli": ("mega", "m"),
            "mega": ("milli", "M"),
            "pico": ("peta", "p"),
            "peta": ("pico", "P"),
        }[pre]
        if not token.startswith(symbol) or len(token) < 2 or id not in key:
            return False
        allowed.update(k.replace(id, other + id[len(pre) :]) for k in list(allowed))
        spans.append(dict(start=int(x), end=int(y)))
    if {x["key"] for x in old["answers"]} != allowed:
        return False

    def normalized(line):
        ranges = [s["printed"] for s in line["segments"] if s["source"] in spans]
        return mark(line["text"], ranges) if len(ranges) == len(spans) else None

    return normalized(a) is not None and normalized(a) == normalized(b)


def last_bit(req, old, new):
    from decimal import Decimal, localcontext
    import datetime, math

    # This exception is only for a generated single initial language use.
    if without(old, "language_scores") != without(new, "language_scores"):
        return False
    try:
        a, ta, ka = old["language_scores"].split("\t")
        b, tb, kb = new["language_scores"].split("\t")
        prev, t, k = req["languages"].split("\t")
        if not (
            ka == kb == k and ta == tb and old["languages"] == [k] and prev == "2.0"
        ):
            return False
        if int(ta) != round(
            datetime.datetime.fromisoformat(req["now"]).timestamp() * 1000
        ):
            return False
        a, b = map(float, (a, b))
        if not (a != b and math.nextafter(a, b) == b):
            return False
        with localcontext() as ctx:
            ctx.prec = 80
            age = max(int(ta) - int(t), 0)
            expected = Decimal(prev) * Decimal("0.5") ** (Decimal(age) / 604800000) + 1
            return all(
                abs(Decimal(x) - expected) <= Decimal(math.ulp(x)) for x in [a, b]
            )
    except (ValueError, KeyError):
        return False
