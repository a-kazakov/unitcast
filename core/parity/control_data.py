"""Recheck individual disputed responses using the recorded request and context."""

import gzip
import json
import os
from pathlib import Path
import subprocess

WORK = Path.cwd()
DATA = Path(__file__).resolve().parents[1] / "data"
REFERENCE = WORK / "reference"


def batch_rows(folder, indexes):
    """Read one-based indices without assuming a particular corpus or batch size."""
    if any(folder.glob("*.json.gz")):
        for path in sorted(folder.glob("*.json.gz")):
            with gzip.open(path) as rows:
                for row in rows:
                    i, _, _, answer = json.loads(row)
                    if i in indexes:
                        yield i, answer
        return
    boundaries = sorted(int(p.stem) for p in folder.glob("*.gz") if p.stem.isdigit())
    for start, stop in zip(boundaries, boundaries[1:] + [float("inf")]):
        wanted = {i for i in indexes if start < i <= stop}
        if not wanted:
            continue
        last = max(wanted)
        with gzip.open(folder / f"{start:07}.gz") as batch:
            for i, line in enumerate(batch, start + 1):
                if i in wanted:
                    yield i, json.loads(line)
                if i == last:
                    break


def changes(source, useful):
    """Read either a full comparison or a targeted rerun with inline responses."""
    folder = Path(source)
    if any(folder.glob("*.json.gz")):
        for path in sorted(folder.glob("*.json.gz")):
            with gzip.open(path) as rows:
                for row in rows:
                    yield json.loads(row)
        return

    indexes = set()
    for path in folder.glob("*.diff"):
        with path.open() as rows:
            for row in rows:
                i, text, kind, fields = json.loads(row)
                if useful(text, kind, fields):
                    indexes.add(i)
    if not indexes:
        return
    with (WORK / "queries.jsonl").open() as rows:
        requests = {i: json.loads(row) for i, row in enumerate(rows, 1) if i in indexes}
    old = dict(batch_rows(REFERENCE, indexes))
    new = dict(batch_rows(folder, indexes))
    for i in sorted(indexes):
        yield i, requests[i], old[i], new[i]


def answers(command, requests):
    payload = "".join(json.dumps(q) + "\n" for q in requests)
    if not payload:
        return []
    env = {**os.environ, "RATES": str(DATA / "corpus/rates-usd.json")}
    raw = subprocess.check_output([WORK / command], input=payload, text=True, env=env)
    return [json.loads(line) for line in raw.splitlines()]


def save(path, records):
    temporary = path.with_suffix(".new")
    temporary.write_text(json.dumps(records, ensure_ascii=False, separators=(",", ":")))
    temporary.replace(path)
