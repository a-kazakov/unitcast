"""Replay ONLY generated January-to-March intervals in the reference.
The alternative context places the query in December so that both next
occurrences have the correct calendar year. Relative history ages stay fixed.
No history is inserted, removed or re-ranked by this script.
"""

from datetime import datetime
from zoneinfo import ZoneInfo
from control_data import WORK as base, answers, save
import json, re
from equivalent_dates import key


def candidates(folder):
    ids = {}
    import gzip

    for path in sorted(folder.glob("*.gz")):
        if not path.stem.isdigit():
            continue
        for i, row in enumerate(gzip.open(path), int(path.stem) + 1):
            if (
                b"20" not in row
                or "−".encode() not in row
                or "÷".encode() not in row
                or b'"parsed":{"text":"(' not in row
            ):
                continue
            original = json.loads(row)
            old = original.get("parsed", {}).get("text", "")
            years = re.findall(r"20\d\d", old)
            if len(years) < 2 or int(years[1]) != int(years[0]) + 1:
                continue
            if "−" not in old or "÷" not in old:
                continue
            ids[i] = (years[0], original, old.replace(years[0], years[1], 1))
    for i, row in enumerate((base / "queries.jsonl").open(), 1):
        if i in ids:
            req = json.loads(row)
            yield i, req, *ids[i]


def translate(text, delta):
    result = []
    for row in text.splitlines():
        score, stamp, entry = row.split("\t", 2)
        result.append(f"{score}\t{int(stamp)+delta}\t{entry}")
    return "\n".join(result)


def replay(source):
    requests = []
    metadata = []
    for i, req, y, before, after in candidates(source):
        if not re.fullmatch(r"\(.+\) / [1-9]\d*", req["text"]):
            print("not a generated quotient", i, req["text"])
            continue
        local = datetime.fromisoformat(req["now"]).astimezone(ZoneInfo(req["zone"]))
        if local.year != int(y) or not (1, 1) < (local.month, local.day) < (3, 1):
            continue
        now = f"{y}-12-20T12:00:00Z"
        delta = (
            int(
                (
                    datetime.fromisoformat(now) - datetime.fromisoformat(req["now"])
                ).total_seconds()
            )
            * 1000
        )
        revised = dict(req, now=now)
        for field in ("favourites", "languages"):
            revised[field] = translate(req[field], delta)
        requests.append(revised)
        metadata.append((i, req, before, after, delta))
    controls = answers("latest-jvm", requests)
    target = base / "yearless_reference.json"
    records = {}
    indexed = {}
    for (i, req, before, after, delta), fixed in zip(metadata, controls, strict=True):
        if fixed.get("parsed", {}).get("text") != after:
            print(
                "reference mismatch",
                i,
                before["parsed"]["text"],
                after,
                fixed.get("parsed"),
            )
            continue
        for field in ("scores", "language_scores"):
            fixed[field] = translate(fixed[field], -delta)
        indexed[i] = req
        records[key(req)] = [before, fixed]
        print(i, before["parsed"]["text"], "=>", after, fixed["answers"][0]["text"])
    save(base / "yearless_indices.json", indexed)
    save(target, records)


if __name__ == "__main__":
    replay(base / "reference")
