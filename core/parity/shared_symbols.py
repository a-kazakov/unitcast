"""English evidence lost solely to the table of shared international symbols."""

from datetime import datetime
from pathlib import Path
import json
import re
import unicodedata

inventory = json.loads(Path(__file__).with_suffix(".json").read_text())
# The generated inventory contains the per-language difference between the
# two actual expanded tables, intersected with English. Match the names as
# whole lexical tokens, even next to digits and superscript exponents.
aliases = {
    code: re.compile(
        r"(?<![^\W\d_])(?:" + "|".join(re.escape(s) for s in names) + r")(?![^\W\d_])"
    )
    for code, names in inventory["new_aliases"].items()
    if names
}


def shared(req, old, new):
    active = req.get("active", [])
    if (
        len(active) != 2
        or active.count("en") != 1
        or req.get("languages")
        or req.get("picks")
    ):
        return False
    if "en" not in old.get("languages", []) or "en" in new.get("languages", []):
        return False
    if sorted(new.get("languages", []) + ["en"]) != sorted(old["languages"]):
        return False
    if not old.get("answers") or not all(
        isinstance(row.get("language_scores"), str) for row in (new, old)
    ):
        return False
    if {
        **new,
        "languages": old["languages"],
        "language_scores": old["language_scores"],
    } != old:
        return False
    other = next(code for code in active if code != "en")
    if other not in aliases:
        return False
    now = datetime.fromisoformat(req.get("now", "2026-12-30T05:36:00Z"))
    if now.tzinfo is None:
        return False
    stored_ms = int(now.timestamp() * 1000)
    added = f"1.0\t{stored_ms}\ten"
    if sorted(old["language_scores"].splitlines()) != sorted(
        new["language_scores"].splitlines() + [added]
    ):
        return False
    text = unicodedata.normalize("NFKC", req["text"]).lower()
    return bool(aliases[other].search(text))
