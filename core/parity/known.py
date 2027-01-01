import re


def without(row, *fields):
    return {k: v for k, v in row.items() if k not in fields}


def scores(row, key):
    return sorted(row.get(key, "").splitlines())


def rejection(req, old, new, section):
    """A diagnostic choice cannot change any successful or stored result."""
    if set(old) != {"buttons", "error"} or set(new) != set(old):
        return
    raw = req["text"].encode("utf-16-le")
    for row in (old, new):
        issue = row["error"]
        if issue["reason"] not in {
            "Syntax",
            "MissingOperator",
            "UnknownWord",
            "InvalidNumber",
            "IncompatibleUnits",
            "OutOfDomain",
            "Incomplete",
        }:
            return
        span = issue["span"]
        x, y = span["start"], span["end"]
        if not 0 <= x <= y <= len(raw) // 2:
            return
        try:
            part = raw[2 * x : 2 * y].decode("utf-16-le")
        except UnicodeDecodeError:
            return
        if not part.strip() and issue["reason"] != "Incomplete":
            return
    if section in {"generated", "soup"}:
        return "broken_expression"
    if old["buttons"] != new["buttons"]:
        return
    reasons = {row["error"]["reason"] for row in (old, new)}
    if len(reasons) == 1 or reasons <= {"Syntax", "MissingOperator"}:
        return "diagnostic_location"
    if section == "bilingual-corpus" and "Incomplete" not in reasons:
        return "bilingual_diagnostic"


def lang_order(req, old, new):
    a, b = old.get("languages"), new.get("languages")
    if a is None or b is None or a == b or sorted(a) != sorted(b):
        return False
    if scores(old, "language_scores") != scores(new, "language_scores"):
        return False
    return without(old, "languages", "language_scores") == without(
        new, "languages", "language_scores"
    )


def presentation(req, old, new):
    """Check the same printed line, menu choices, selections and stored result."""
    if not old.get("answers") or without(old, "menus", "parsed") != without(
        new, "menus", "parsed"
    ):
        return
    if len(old["menus"]) != len(new["menus"]):
        return
    for a, b in zip(old["menus"], new["menus"]):
        if without(a, "options") != without(b, "options"):
            return
        if sorted(a["options"], key=str_choice) != sorted(b["options"], key=str_choice):
            return
    a, b = old["parsed"], new["parsed"]
    if a == b:
        return "choice_order"
    if without(a, "segments") != without(b, "segments"):
        return
    raw = req["text"].encode("utf-16-le")
    if len(a["segments"]) != len(b["segments"]):
        return
    for x, y in zip(a["segments"], b["segments"]):
        if without(x, "source") != without(y, "source"):
            return
        if x == y:
            continue
        left, right = x["source"], y["source"]
        for span in [left, right]:
            i, j = span["start"] * 2, span["end"] * 2
            if not 0 <= i < j <= len(raw):
                return
            try:
                if not raw[i:j].decode("utf-16-le").strip():
                    return
            except UnicodeDecodeError:
                return
        # Same token, with or without its attached suffix or repeated target.
        if (left["start"] - right["start"]) * (left["end"] - right["end"]) > 0:
            return
    return "source_extent"


def str_choice(option):
    return option["reading"], option["name"]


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


def recorded_choice(req, old, new):
    """A second interpretation can add a menu and its default to fresh history."""
    if set(req) != {"active", "text"} or not old.get("answers"):
        return False
    if len(new.get("menus", [])) != len(old["menus"]) + 1:
        return False
    extra = [m for m in new["menus"] if m not in old["menus"]]
    if len(extra) != 1:
        return False
    menu = extra[0]
    selected = menu["selected"]
    span = menu["span"]
    if not 0 <= span["start"] < span["end"] <= len(req["text"].encode("utf-16-le")) // 2:
        return False
    labels = {o["reading"]: o["name"] for o in menu["options"]}
    line = old["parsed"]["text"]
    name = labels.get(selected)
    if len(set(labels.values())) < 2 or not name:
        return False
    # A scale or unit can label just the corresponding part of the line.
    scale = re.fullmatch(r"~(.+)=\d+", selected)
    if scale:
        source = req["text"].encode("utf-16-le")
        if source[2 * span["start"] : 2 * span["end"]] != scale[1].encode("utf-16-le"):
            return False
    unit = re.fullmatch(r"1\*(.+)\^1", selected)
    if name != line and not (
        scale and name in re.findall(r"\d[\d,.]*", line)
        or unit and unit[1] in old["units"] and name in line.split()
    ):
        return False
    key = f'{span["start"]}:{span["end"]}:{selected}:default'
    if key in old["readings"] or new["readings"].count(key) != 1:
        return False
    if old["readings"] != [k for k in new["readings"] if k != key]:
        return False
    if [m for m in new["menus"] if m != menu] != old["menus"]:
        return False
    predicted = dict(old, menus=new["menus"], readings=new["readings"])
    predicted["history"] = "\t".join(old["history"].split("\t")[:2] + new["readings"])
    if selected.startswith("~") and selected not in old["units"]:
        predicted["units"] = old["units"] + [selected]
        predicted["scores"] = "\n".join(
            old["scores"].splitlines() + ["1.0\t1798608960000\t" + selected]
        )
    return predicted == new
