"""Replay choices from a recording, including defaults hidden from the menu.

Run this script in a parity working directory after recording and building
both executables. picked.json.gz contains each request and both complete
responses. picks.diff lists every unequal field without parity exceptions.
"""

from collections import Counter
import gzip
import json
from pathlib import Path
import random

from batches import batches, sections
from compare import diff
from control_data import answers


def stored(response):
    return response["history"].split("\t")[2:]


def sample():
    """Choose one history per ordered language list and source, plus corpus strata."""
    rng = random.Random(0)
    counts = Counter()
    chosen = {}
    with open("queries.jsonl") as requests:
        for start in batches():
            with gzip.open(f"reference/{start:07}.gz") as recording:
                for i, row in enumerate(recording, start + 1):
                    request = next(requests)
                    section = sections[i - 1]
                    # The repeated corpus and random inputs are much larger
                    # than the language rows. Spread probes across each batch.
                    if section == "bilingual-corpus" and i % 67:
                        continue
                    if section == "generated" and i % 19:
                        continue
                    if section in ("soup", "limits"):
                        continue
                    old = json.loads(row)
                    if not old.get("history") or not stored(old):
                        continue
                    req = json.loads(request)
                    group = (section, *req.get("active", ["en"]))
                    if section == "corpus":
                        menus = old["menus"]
                        group += (
                            len(stored(old)) > len(menus),
                            min(len(menus), 2),
                            any(m["selected"].startswith("@") for m in menus),
                            old["many_targets"],
                            i % 8,
                        )
                    counts[group] += 1
                    if rng.randrange(counts[group]) == 0:
                        chosen[group] = (i, req, old)
    return sorted(chosen.values())


def probes():
    for i, req, old in sample():
        saved = stored(old)
        yield i, "default", dict(req, picks=saved)
        explicit = []
        for menu in old["menus"]:
            start, end = menu["span"]["start"], menu["span"]["end"]
            for option in menu["options"]:
                if option["reading"] != menu["selected"]:
                    explicit.append(f"{start}:{end}:" + option["reading"])
                    break
        if explicit:
            yield i, "explicit", dict(req, picks=explicit[:1])
            if len(explicit) > 1:
                yield i, "joint", dict(req, picks=explicit)


def replay(probes, records, differences):
    queries = [request for _, _, request in probes]
    reference = answers("latest-jvm", queries)
    latest = answers("latest", queries)
    totals = Counter()
    changed = Counter()
    reopen = []
    for (i, kind, req), old, new in zip(probes, reference, latest, strict=True):
        totals[kind] += 1
        record = [i, kind, req, old, new]
        print(json.dumps(record, ensure_ascii=False), file=records)
        if old != new:
            changed[kind] += 1
            print(i, kind, req["text"], req["picks"], file=differences)
            for path, left, right in diff(old, new):
                print(f"  {path}: {left!r} != {right!r}", file=differences)
        if kind in ("explicit", "joint") and old.get("history"):
            # Open the entry written by the installed app, with its new
            # unit and language scores, in both versions of the reader.
            saved = dict(
                req,
                picks=stored(old),
                favourites=old["scores"],
                languages=old["language_scores"],
            )
            reopen.append((i, "reopen-" + kind, saved))
    for kind, total in sorted(totals.items()):
        print(f"{kind}: {changed[kind]} differences in {total} requests")
    return reopen


if __name__ == "__main__":
    with gzip.open("picked.json.gz", "wt") as records, Path("picks.diff").open("w") as diff_file:
        saved = replay(list(probes()), records, diff_file)
        replay(saved, records, diff_file)
