"""Fresh queries only. Check saved defaults independently of the answer comparison."""

from datetime import datetime

from bilingual import controls
from known import without


def recorded(req, row):
    now = datetime.fromisoformat(req.get("now", "2026-12-30T05:36:00Z"))
    stamp = int(now.timestamp()) * 1000

    def uses(keys):
        return "\n".join(f"1.0\t{stamp}\t{key}" for key in keys)

    picks = row["readings"]
    return (
        all(p.endswith(":default") for p in picks)
        and all(
            f"{m['span']['start']}:{m['span']['end']}:{m['selected']}:default" in picks
            and any(o["reading"] == m["selected"] for o in m["options"])
            for m in row["menus"]
        )
        and [req["text"].strip(), row["answers"][0]["text"], *picks] == row["history"].split("\t")
        and uses(row["units"]) == row["scores"]
        and set(row["languages"]) <= set(req["active"])
        and uses(row["languages"]) == row["language_scores"]
    )


def options(row):
    return {
        (m["selected"], o["reading"])
        for m in row["menus"]
        for o in m["options"]
        if o["reading"] != m["selected"]
    }


def choices(req, old, new, section):
    if section not in {"language", "localized", "bilingual-corpus"} or (
        req.keys() - {"text", "active", "shown", "format", "zone", "now"}
    ):
        return
    query = req["text"]
    english = controls.get(query) if section == "bilingual-corpus" else None
    before, after = old.get("answers"), new.get("answers")
    if not after:
        if english == new:
            return "english_diagnostic"
        if not before and {v["error"]["reason"] for v in (old, new)} == {
            "Incomplete", "IncompatibleUnits"
        }:
            return "incomplete_conversion"
        return
    if not recorded(req, new):
        return
    if before != after:
        if not english:
            return
        # Every digit and copy must match the recorded English calculation.
        if after == english.get("answers"):
            line = new["parsed"]["text"]
            if line == english["parsed"]["text"] or (
                line.endswith("→ inches + feet")
                and line.replace("inches + feet", "feet + inches") == english["parsed"]["text"]
            ):
                return "english_reading"
        # Lowercase prefixes no longer offer a second, capitalized scale.
        # A mixed target can have a superfluous inch-only fallback too.
        if before and "mm" in query and "millimeters" in new["parsed"]["text"] and (
            after == english.get("answers", [])[:1]
            or after == before[:-1] and before[-1]["units"] in (["inch"], ["inch/hour"])
        ):
            return "case_sensitive_target"
        return
    if old["parsed"] != new["parsed"]:
        if english == new:
            return "english_reading"
        return
    if old["buttons"] != new["buttons"]:
        def keys(rows):
            return [row["key"] for row in rows]

        if not new["buttons"] or keys(new["buttons"]) not in (
            keys(old["buttons"] or []), keys(after)
        ):
            return
    if old["languages"] != new["languages"] and not (
        set(new["languages"]) <= set(old["languages"]) and "en" in req["active"]
    ):
        return
    if without(old, "languages", "language_scores") == without(new, "languages", "language_scores"):
        if "sl" in req["active"] and "in" in query.split():
            return "shared_connector"
        return
    # Limit removed alternatives to known competing roles or symbols.
    lost = options(old) - options(new)
    if all(
        selected.startswith("~in=") and (alternate.startswith("~in=") or alternate == "1*inch^1")
        or (selected, alternate) in {
            ("1*inch^1", "~in=ahead-before+in"),
            ("1*arcminute^1", "~min=Subtract+past-oclock"),
            ("1*week^1", "~w=at+in+per"),
            ("~ang=article+in+silent", "1*ANG^1"),
            ("1*kilometer^1", "1*metric-horsepower^1"),
            ("1*meter^1", "1*nautical-mile^1"),
            ("1*milligram^1", "1*megagram^1"),
            ("1*millimeter^1", "1*megameter^1"),
            ("1*kilogram^1", "1*kilometer^1"),
            ("1*foot^1", "1*HUF^1"),
            ("1*gallon^1", "1*galileo^1"),
        }
        for selected, alternate in lost
    ):
        if old["menus"] != new["menus"]:
            return "connector_choices"
        if old["readings"] != new["readings"] and old["units"] == new["units"]:
            return "target_defaults"
