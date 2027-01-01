import re
from sources import languages


def disconnected(req, old, new):
    """Two complete questions with no operator, or an amount added to a price."""
    if (
        not old.get("answers")
        or set(new) != {"error", "buttons"}
        or len(req.get("active", [])) != 1
        or new["error"]["reason"] not in {
            "Syntax", "MissingOperator", "UnknownWord", "IncompatibleUnits", "OutOfDomain", "Incomplete"
        }
    ):
        return
    text = req["text"]
    span = new["error"]["span"]
    if not 0 <= span["start"] < span["end"] <= len(text.encode("utf-16-le")) // 2:
        return
    rows = languages[req["active"][0]]
    if text in rows:
        return
    if any(text.startswith(q + " ") and text[len(q) + 1 :] in rows for q in rows):
        return "joined_questions"
    n, operator, question = text.partition(" + ")
    if n.isdecimal() and operator and question in rows and "%" in question:
        if new["error"]["reason"] == "IncompatibleUnits":
            return "added_discount"


def without(row, *fields):
    return {k: v for k, v in row.items() if k not in fields}


def scores(row, key):
    return sorted(row.get(key, "").splitlines())


def rejection(req, old, new, section):
    """A diagnostic choice cannot change any successful or stored result."""
    generated = section in {"generated", "soup"}
    raw = req["text"].encode("utf-16-le")
    for row in (old, new):
        # The evaluator can reject a parsed expression that another
        # grammar rejects earlier. Neither path can store a result.
        fields = {"buttons", "error"}
        if generated and "parsed" in row and row.get("error", {}).get("reason") in {"OutOfDomain", "Undefined"}:
            fields.update(("parsed", "menus"))
        if set(row) != fields:
            return
        issue = row["error"]
        if issue["reason"] not in {
            "Syntax",
            "MissingOperator",
            "UnknownWord",
            "InvalidNumber",
            "IncompatibleUnits",
            "OutOfDomain",
            "Undefined",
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
    if generated:
        return "broken_expression"
    if old["buttons"] != new["buttons"]:
        return
    reasons = {row["error"]["reason"] for row in (old, new)}
    if (section == "docs" and old["error"]["reason"] == "Incomplete"
            and new["error"]["reason"] == "IncompatibleUnits"):
        return "documented_error"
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
    """A use of a unit or language decays its own previous score by the same rule."""
    from decimal import Decimal, localcontext
    import datetime, math

    if without(old, "scores", "language_scores") != without(new, "scores", "language_scores"):
        return False
    changed = False
    try:
        for field, initial, used in [
            ("scores", "favourites", "units"),
            ("language_scores", "languages", "languages"),
        ]:
            if old.get(field) == new.get(field):
                continue
            # Keep every unchanged record, the order and the timestamp.
            pairs = zip(old[field].splitlines(), new[field].splitlines(), strict=True)
            (left, right), = [(x, y) for x, y in pairs if x != y]
            a, ta, ka = left.split("\t")
            b, tb, kb = right.split("\t")
            if ka != kb or ta != tb or ka not in old[used]:
                return False
            if int(ta) != round(datetime.datetime.fromisoformat(req["now"]).timestamp() * 1000):
                return False
            records = (row.split("\t") for row in req[initial].splitlines())
            (prev, t), = [(x, y) for x, y, key in records if key == ka]
            a, b = map(float, (a, b))
            if a == b or math.nextafter(a, b) != b:
                return False
            with localcontext() as ctx:
                ctx.prec = 80
                age = max(int(ta) - int(t), 0)
                expected = Decimal(prev) * Decimal("0.5") ** (Decimal(age) / 604800000) + 1
                if float(expected) not in (a, b):
                    return False
            changed = True
    except (ValueError, KeyError, ArithmeticError):
        return False
    return changed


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


def learned_defaults(req, old, new):
    """Only fresh input. Saved or explicit choices are never compared this way."""
    if set(req) != {"active", "text"} or not old.get("answers") or not new.get("answers"):
        return
    if old["answers"] != new["answers"] or old["parsed"] != new["parsed"]:
        return
    result = old
    if old["languages"] != new["languages"]:
        # A correction of a candidate is no longer evidence for a language.
        if len(req["active"]) != 2 or new["languages"] or new["language_scores"]:
            return
        if not set(old["languages"]) <= set(req["active"]):
            return
        if scores(old, "language_scores") != sorted(
            "1.0\t1798608960000\t" + code for code in old["languages"]
        ):
            return
        result = dict(old, languages=[], language_scores="")
        if result == new:
            return "shared_words"

    # A chosen target may be unambiguous on the printed line yet have
    # multiple lexical roles. Keep its written meaning in the stored query.
    extra = [key for key in new["readings"] if key not in result["readings"]]
    units = set(re.findall(r"[\w-]+", " ".join(new["units"])))
    if len(extra) == 1:
        match = re.fullmatch(r"(\d+):(\d+):1\*([\w-]+)\^1:default", extra[0])
        if match and match[3] in units:
            i, j = int(match[1]), int(match[2])
            if not 0 <= i < j <= len(req["text"].encode("utf-16-le")) // 2:
                return
            if result["readings"] == [k for k in new["readings"] if k != extra[0]]:
                history = "\t".join(result["history"].split("\t")[:2] + new["readings"])
                if dict(result, readings=new["readings"], history=history) == new:
                    return "target_default"
    if recorded_choice(req, result, new):
        return "recorded_choice"


def additional_options(old, new):
    if not old.get("menus") or without(old, "menus") != without(new, "menus"):
        return False
    if len(old["menus"]) != len(new["menus"]):
        return False
    for first, second in zip(old["menus"], new["menus"]):
        if without(first, "options") != without(second, "options"):
            return False
        choices = second["options"]
        if any(not x["name"].strip() for x in choices):
            return False
        if len({x["reading"] for x in choices}) != len(choices):
            return False
        if any(x not in choices for x in first["options"]):
            return False
    return True


def compound_spelling(old, new):
    """Only a commuted numerator or an explicit denominator of one may change."""
    import json

    if len(old.get("answers", ())) != 1 or len(new.get("answers", ())) != 1:
        return False
    a, b = old["answers"][0], new["answers"][0]
    before, after = a["unit"], b["unit"]
    if not before or before == after or a["number"] != b["number"]:
        return False
    changed = json.dumps(old, ensure_ascii=False, sort_keys=True)
    if before.replace("/1 ", "/") == after:
        if not a["key"] or a["key"].replace("/1 ", "/") != b["key"]:
            return False
        # Removing "1 " shortens the final printed unit by two characters.
        changed = changed.replace(before, after).replace(a["key"], b["key"])
        row = json.loads(changed)
        last = row["parsed"]["segments"][-1]["printed"]
        if last["end"] != len(old["parsed"]["text"]):
            return False
        last["end"] -= 2
        return row == new
    first, *denom = before.split("/")
    second, *divisor = after.split("/")
    if a["key"] != b["key"] or denom != divisor:
        return False
    if sorted(first.split("·")) != sorted(second.split("·")):
        return False
    changed = json.dumps([a, old["history"]], ensure_ascii=False)
    answer, history = json.loads(changed.replace(before, after))
    return dict(old, answers=[answer], history=history) == new


def written_line(req, old, new):
    """Only the rendering of a splice changed. Preserve even the hidden copy texts."""
    if not new.get("answers") or without(old, "parsed") != without(new, "parsed"):
        return False
    line = new["parsed"]
    if not line["text"].strip() or not line["segments"]:
        return False
    for s in line["segments"]:
        for field, text in [("printed", line["text"]), ("source", req["text"])]:
            start, end = s[field]["start"], s[field]["end"]
            if not 0 <= start <= end <= len(text.encode("utf-16-le")) // 2:
                return False
    return True


def fragments(req, old, new, section):
    if section == "limits" and old.get("error", {}).get("reason") == "TooComplex":
        # This input contains a hundred independent multiplications. Check
        # the total and the unrounded first copy against the literal counts.
        terms = req["text"].split(" + ")
        if terms == ["$3 each for 5 items"] * 100 and new.get("answers"):
            total = new["answers"][0]
            if (
                total["text"] == "1,500.00 USD"
                and total["rounded_at"] is None
                and total["copies"][0]["text"] == "1500.00"
                and new["parsed"]["text"].split(" + ") == ["5 items × 3 USD/item"] * len(terms)
            ):
                return "long_total"
    if section not in {"generated", "soup"} or not new.get("answers"):
        return
    if written_line(req, old, new):
        return "grouping"
    buttons = new["buttons"]
    if old.get("buttons") != buttons and without(old, "buttons") == without(new, "buttons"):
        if buttons is None:
            return
        # A suggested unit should be one of the answers or already offered.
        available = {x["key"] for x in new["answers"] + (old["buttons"] or [])}
        if all(b["key"] in available and b["text"].strip() for b in buttons):
            return "splice_buttons"
    if section == "soup" and old.get("answers") and len(old["answers"]) == len(new["answers"]) == 1:
        before, after = old["answers"][0], new["answers"][0]
        if (
            before["kind"] == "Combined" and after["key"] == "degree"
            and before["text"] == after["text"] and after["text"] in {"180°", "−90°"}
            and before["rounded_at"] is None and after["rounded_at"] is None
            and old["parsed"]["text"].replace(" + degrees", " → degrees") == new["parsed"]["text"]
        ):
            return "angular_targets"
