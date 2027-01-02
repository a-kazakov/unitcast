"""Rebuild a deterministic full-response comparison workload from the checked-out data."""

from pathlib import Path
import json

root = Path(__file__).resolve().parents[2]
data = root / "core/data"
corpus = [
    json.loads(row)["query"]
    for row in (data / "corpus/corpus.jsonl").read_text().splitlines()
    if row.strip()
]
languages = {"en": corpus}
for f in sorted((data / "corpus/languages").glob("*.txt")):
    languages[f.stem] = [
        line.split("|")[0].strip()
        for line in f.read_text().splitlines()
        if line.strip() and not line.startswith("#")
    ]
assert len(languages) == 75
for line in (data / "corpus/short_forms.txt").read_text().splitlines():
    if line and not line.startswith("#"):
        code, query, _ = line.split(" | ", 2)
        languages[code].append(query)
