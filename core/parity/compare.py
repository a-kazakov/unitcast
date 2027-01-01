"""Compare every serialized field. Produce compact snapshots before applying any exceptions."""

from pathlib import Path
import collections, gzip, json, sys
from sources import corpus, languages


def reason(v):
    return v.get("error", {}).get("reason", "OK")


def desc(x):
    return str(x).replace("\n", " ")[:132]


def diff(a, b, path=""):
    if a == b:
        return
    if type(a) == type(b):
        if type(a) == dict:
            for k in a.keys() | b.keys():
                if k not in a or k not in b:
                    yield path + "." + k, a.get(k), b.get(k)
                else:
                    yield from diff(a[k], b[k], path + "." + k)
            return
        if type(a) == list:
            if len(a) != len(b):
                yield path + ".length", len(a), len(b)
            for i, (x, y) in enumerate(zip(a, b)):
                yield from diff(x, y, path + "[]")
            return
    yield path, a, b


work = Path("results")
sections = Path("sections.txt").read_text().splitlines()
reference = Path("revision").read_text().strip()


def batches():
    return [0, *range(len(corpus), len(sections), 10000)]


def snapshot():
    with open("queries.jsonl") as requests:
        n = 0
        for start in batches():
            if n != start:
                raise ValueError(f"batch size mismatch at {n}")
            batch = f"{start:07}.gz"
            with gzip.open(Path("reference") / batch) as old, gzip.open(
                work / batch
            ) as new, gzip.open(
                work / f"{start:07}.json.gz", "wt", compresslevel=1
            ) as out:
                for a, b in zip(old, new, strict=True):
                    q = next(requests)
                    n += 1
                    a, b = json.loads(a), json.loads(b)
                    if a != b:
                        print(
                            json.dumps([n, json.loads(q), a, b], ensure_ascii=False),
                            file=out,
                        )
            print(n, flush=True)
        if n != len(sections) or requests.read():
            raise ValueError("response count mismatch")


def report():
    from accept import classify

    counts = collections.Counter()
    kinds = collections.Counter()
    groups = collections.Counter()
    last = 0
    with (work / "open.diff").open("w") as out, (work / "verdicts.txt").open(
        "w"
    ) as decisions:
        for start in batches():
            with gzip.open(work / f"{start:07}.json.gz") as data:
                for line in data:
                    n, req, a, b = json.loads(line)
                    if not last < n <= len(sections):
                        raise ValueError(n)
                    last = n
                    text = req["text"]
                    status, rule = classify(req, a, b, sections[n - 1])
                    counts[status] += 1
                    print(n, status, rule, file=decisions)
                    if status != "open":
                        continue
                    groups[sections[n - 1]] += 1
                    if "error" in a or "error" in b:
                        cat = reason(a) + "/" + reason(b)
                    elif a["parsed"]["text"] != b["parsed"]["text"]:
                        cat = "line"
                    elif a["answers"][0]["text"] != b["answers"][0]["text"]:
                        cat = "main"
                    elif [x["text"] for x in a["answers"]] != [
                        x["text"] for x in b["answers"]
                    ]:
                        cat = "other"
                    else:
                        cat = "metadata"
                    kinds[cat] += 1
                    detail = {}
                    for k, x, y in sorted(diff(a, b), key=lambda x: x[0]):
                        if k not in detail:
                            detail[k] = [desc(x), desc(y)]
                    print(
                        json.dumps([n, text[:250], cat, detail], ensure_ascii=False),
                        file=out,
                    )
    total = len(sections)
    summary = f"PARITY {total-sum(counts.values())} equal, {counts['accepted']} accepted, {counts['old bugs']} old bugs, {counts['open']} open, of {total}, {len(languages)} languages {reference}"
    (work / "summary.txt").write_text(summary + "\n")
    print(summary)
    print(groups.most_common(), kinds.most_common())


if __name__ == "__main__":
    if sys.argv[1:] == ["snapshot"]:
        snapshot()
    else:
        report()
