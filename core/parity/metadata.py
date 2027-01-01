"""Presentation and selection of a rate in generated combinations."""

from known import scores, without, written_line


def menus(row):
    return {
        (m["span"]["start"], m["span"]["end"], m["selected"]):
            frozenset(o["reading"] for o in m["options"])
        for m in row["menus"]
    }


def stored(req, row):
    records = row["readings"]
    history = row["history"].split("\t")
    return (
        history == [req["text"].rstrip(), row["answers"][0]["text"], *records]
        and all(r.endswith(":default") for r in records)
        and all(
            pick in choices and f"{start}:{end}:{pick}:default" in records
            for (start, end, pick), choices in menus(row).items()
        )
    )


def metadata(req, old, new, section):
    if not old.get("answers") or not new.get("answers") or req.get("picks"):
        return
    a, b = old["parsed"]["text"], new["parsed"]["text"]
    if section in {"bilingual-corpus", "language"} and written_line(req, old, new):
        # An article supplies the implicit numeral in a question about one unit.
        if a == b and a.startswith("1 ") and a.endswith(" → grams"):
            return "article_source"
        if a != b and a.replace(" rand", " ZAR").replace("/pounds", "/pound") == b:
            return "unit_inflection"
    if section != "generated":
        return
    if (sorted(old["units"]) == sorted(new["units"])
            and scores(old, "scores") == scores(new, "scores")
            and written_line(req, dict(old, units=new["units"], scores=new["scores"]), new)):
        return "commuting_product"
    if (old["buttons"] and not new["buttons"] and "20%" in a and "20%" in b
            and written_line(req, dict(old, buttons=[]), new)):
        return "discount_buttons"
    if without(old, "menus", "readings", "history", "parsed") != without(
        new, "menus", "readings", "history", "parsed"
    ) or a != b or not all(stored(req, row) for row in [old, new]):
        return
    left, right = menus(old), menus(new)
    if left.items() < right.items():
        return "additional_options"
    if not right.items() < left.items() or old["parsed"] != new["parsed"]:
        return
    # A written price or rate resolves a unit. Keep only menus whose
    # alternate interpretation does not introduce unrelated dimensions.
    dropped = set(left) - set(right)
    cases = {
        ("1*kilogram^1", "1*kilometer^1"),
        ("1*kilometer^1", "1*kilogram^1"),
        ("1*gram^1", "1*standard-gravity^1"),
        ("1*gram^1", "1*PLN-cent^1"),
        ("1*MMK^1", "1*piece^1"),
        ("1*MMK^1", "1*kilosecond^1"),
    }
    omitted = {f"{i}:{j}:{pick}:default" for i,j,pick in dropped}
    if ([p for p in old["readings"] if p not in omitted] == new["readings"]
            and "/" in b and all((key[2], option) in cases
                for key in dropped for option in left[key] - {key[2]})):
        return "rate_choices"


def scalar_copy(req, old, new):
    """A mixed and a single-unit destination coincide when the small part is zero."""
    if req.get("picks") or not old.get("answers") or len(new.get("answers", [])) != 2:
        return False
    mixed, single = new["answers"]
    if mixed["kind"] != "Combined" or old["answers"] != [mixed] or single["kind"] != "Quantity":
        return False
    return (
        single["text"] == mixed["text"] == single["number"] + " " + single["unit"]
        and single["label"].startswith(single["text"] + " (")
        and single["units"] == mixed["units"] + ["~in=ahead-before+in"]
        and single["key"] in mixed["units"]
        and not single["rounded_at"] and not single["precise"] and not single["exact"]
        and [(x["way"], x["text"], x["shown"]) for x in single["copies"]] == [
            ("Number", single["number"], single["number"]),
            ("WithUnits", mixed["text"], mixed["text"]),
        ]
        and old["parsed"]["text"].replace("→ inches + ", "→ in + ") == new["parsed"]["text"]
        and old["buttons"] == new["buttons"]
        and stored(req, new)
    )
