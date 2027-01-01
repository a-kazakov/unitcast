"""Repair only the exposed identifiers in a reference response.

Derive target names and offset corrections entirely from the old record.
Callers still compare every field, including all numbers and copy metadata.
"""

from copy import deepcopy

CONNECTOR = "in=ahead-before+in"
WEEK = "week:апта"


def destination(old, answer):
    """The connector replaces the first part of the written mixed target."""
    target = old["parsed"]["text"].rpartition(" → ")[2]
    first, _, rest = target.partition(" + ")
    if first.split("/")[0] != "in" or not rest:
        return None
    # An ambiguous target can keep its short spelling in the formula.
    unit, slash, below = rest.partition("/")
    name = {"mm": "millimeters", "nm": "nanometers"}.get(unit, unit)
    name += slash + below
    text = answer["text"]
    return text if name in text else f"{text} ({name})"


def duration(answer):
    fixed = deepcopy(answer)
    for field in ("number", "text", "label"):
        fixed[field] = fixed[field].replace(WEEK, "апта")
    for item in fixed["copies"]:
        for field in ("text", "shown"):
            item[field] = item[field].replace(WEEK, "апта")
    # Offsets count UTF-16 code units. Removing the ASCII key moves only
    # the numeric spans following the first amount.
    prefix = answer["text"].partition(WEEK)[0]
    cut = len(prefix.encode("utf-16-le")) // 2
    for span in fixed["numbers"]:
        if span["start"] >= cut + len("week:"):
            span["start"] -= len("week:")
            span["end"] -= len("week:")
    return fixed


def correct_labels(req, old):
    shown = req.get("shown", "en")
    fixed = old
    for i, answer in enumerate(old.get("answers", ())):
        if (
            shown == "kk"
            and answer["kind"] == "Combined"
            and "week" in answer["units"]
            and answer["text"].count(WEEK) == 1
        ):
            replacement = duration(answer)
        elif (
            shown == "en"
            and "~" + CONNECTOR in answer["units"]
            and answer["label"] == answer["text"] + f" ({CONNECTOR})"
            and (label := destination(old, answer))
        ):
            replacement = dict(answer, label=label)
        else:
            continue
        if fixed is old:
            fixed = dict(old, answers=old["answers"].copy())
        fixed["answers"][i] = replacement
    return fixed


def corrected_labels(req, old, new):
    fixed = correct_labels(req, old)
    return fixed is not old and fixed == new
