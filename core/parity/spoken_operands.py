"""Recheck arithmetic when a spoken operand begins with a unit spelling."""

from copy import deepcopy
import json
from pathlib import Path
import re
import sys

from control_data import DATA, WORK, answers, changes, save

cache = WORK / "spoken_operands.json"
checked = json.loads(cache.read_text()) if cache.exists() else []


def spoken_operand(req, old, new):
    return (
        old.get("error", {}).get("reason") == "MissingOperator"
        and [req, old, new] in checked
    )


def vocabulary():
    result = set()
    for name in ("calendar", "words"):
        rows = (DATA / "language" / "en" / f"{name}.txt").read_text().splitlines()
        for row in rows:
            role, _, names = row.partition(": ")
            if role in ("article", "and") or role.startswith(("number ", "part ")):
                result.update(names.split(", "))
    return result


def grouped(req, old, new, words):
    """Insert parentheses and move only the source spans and query in history."""
    if (
        req.get("active", ["en"]) != ["en"]
        or old.get("error", {}).get("reason") != "MissingOperator"
        or not new.get("answers")
    ):
        return
    text = req["text"]
    error = old["error"]["span"]
    for match in re.finditer(r"[*/] +([a-z]+) +([a-z]+)", text):
        if match.span(2) != (error["start"], error["end"]):
            continue
        start = match.start(1)
        end = start
        for token in re.finditer("[a-z]+", text[start:]):
            name = token.group()
            if name not in words or text[end : start + token.start()] not in (
                "",
                " ",
                "-",
            ):
                break
            end = start + token.end()
        if end < match.end(2) or any(ord(c) > 0xFFFF for c in text):
            continue
        control = text[:start] + "(" + text[start:end] + ")" + text[end:]
        expected = deepcopy(new)
        for part in expected["parsed"]["segments"]:
            span = part["source"]
            span["start"] += int(span["start"] >= start) + int(span["start"] >= end)
            span["end"] += int(span["end"] > start) + int(span["end"] > end)
        if not expected["history"].startswith(text + "\t"):
            continue
        expected["history"] = control + expected["history"][len(text) :]
        return dict(req, text=control), expected


def refresh(source):
    from menu_fixes import correction

    words = vocabulary()
    requests, candidates = [], []
    for _, req, old, new in changes(
        source, lambda _, kind, __: kind == "MissingOperator/OK"
    ):
        control = grouped(req, old, new, words)
        if control:
            grouped_req, expected = control
            requests.append(grouped_req)
            candidates.append(([req, old, new], expected))
    reference = answers("latest-jvm", requests)
    current = answers("latest", requests)
    accepted = [
        row
        for (row, expected), query, before, after in zip(
            candidates, requests, reference, current, strict=True
        )
        if expected == after and (before == after or correction(query, before, after))
    ]
    save(cache, accepted)
    print(f"{len(accepted)} of {len(requests)} spoken operands verified by grouping")


if __name__ == "__main__":
    refresh(Path(sys.argv[1] if len(sys.argv) > 1 else "results"))
