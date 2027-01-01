"""Replay ONLY generated January-to-March intervals in the reference.
The alternative context places the query in December so that both next
occurrences have the correct calendar year. Relative history ages stay fixed.
No history is inserted, removed or re-ranked by this script.
"""

from datetime import datetime
from zoneinfo import ZoneInfo
from control_data import WORK as base, answers, batch_rows, save
import json, re
from equivalent_dates import key


# Only these unqualified intervals begin on January 1 and end in March.
# A separate division or an explicit clock leaves their endpoint rule intact.
intervals = {
    "1 yanvardan 1 marta qədər neçə gün": 1,
    "od 1. ledna do 15. března": 15,
    "जनवरी 1 देखि मार्च 15 सम्म": 15,
    "van 1 januari tot 15 maart": 15,
    "ଜାନୁଆରୀ 1ରୁ ମାର୍ଚ୍ଚ 15 ପର୍ଯ୍ୟନ୍ତ": 15,
    "od 1 stycznia do 15 marca": 15,
    "1 ocak ile 5 mart arasında kaç gün var": 5,
    "1-yanvardan 1-martgacha necha kun": 1,
    "ରାତି 9ଟା 30 ମିନିଟ ଜାନୁଆରୀ 1ରୁ ମାର୍ଚ୍ଚ 15 ପର୍ଯ୍ୟନ୍ତ": 15,
    "între 1 ianuarie și 15 martie 2 ore și jumătate în minute": 15,
}


def candidates(folder):
    pending = {}
    with (base / "queries.jsonl").open() as rows:
        for i, row in enumerate(rows, 1):
            if '"now"' not in row:
                continue
            req = json.loads(row)
            grouped = re.fullmatch(r"\((.+)\) / [1-9]\d*", req["text"])
            text = grouped[1] if grouped else req["text"]
            if text not in intervals:
                continue
            local = datetime.fromisoformat(req["now"]).astimezone(ZoneInfo(req["zone"]))
            if (1, 1) < (local.month, local.day) < (3, intervals[text]):
                pending[i] = req, local.year
    for i, original in batch_rows(folder, set(pending)):
        req, year = pending[i]
        old = original.get("parsed", {}).get("text", "")
        if "−" in old and re.findall(r"20\d\d", old) == [str(year), str(year + 1)]:
            yield i, req, year, original, old.replace(str(year), str(year + 1), 1)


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
