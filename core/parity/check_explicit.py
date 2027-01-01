"""Check every claimed scale redundancy by forcing the alternative in Kotlin."""

from collections import Counter
import sys
from control_data import changes, answers
from pathlib import Path
from explicit_scale import explicit_scale, patterns


def controls(folder):
    for i, req, old, _ in changes(
        Path(folder),
        lambda text, kind, fields: any(p.fullmatch(text) for p in patterns),
    ):
        if not any(p.fullmatch(req["text"]) for p in patterns) or not old.get(
            "readings"
        ):
            continue
        expected = dict(
            old,
            history=req["text"] + "\t" + old["answers"][0]["text"],
            menus=[],
            readings=[],
        )
        if not explicit_scale(req, old, expected):
            continue
        for reading in old["readings"]:
            start, end = reading.split(":")[:2]
            changed = {**req, "picks": [f"{start}:{end}:1*fahrenheit^1"]}
            yield i, changed, old, int(end) == len(req["text"])


def verify(old, other, at_end):
    if at_end:
        assert other.get("error", {}).get("reason") == "Syntax"
    else:
        assert other["answers"] == old["answers"]
        assert other["parsed"]["text"] == old["parsed"]["text"]


if __name__ == "__main__":
    rows = list(controls(sys.argv[1] if len(sys.argv) > 1 else "results"))
    assert rows
    actual = answers("latest-jvm", [req for _, req, _, _ in rows])
    counts = Counter()
    for (i, q, old, last), line in zip(rows, actual, strict=True):
        verify(old, line, last)
        counts["invalid" if last else "same_answer"] += 1
    print(len({i for i, *_ in rows}), counts)
