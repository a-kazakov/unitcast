"""Supplement a frozen recording without changing any of its batch boundaries.

Compare every field when a sign, percentage or unsigned amount follows a
price or speed. Keep every disagreement for inspection, including errors.
"""
import json
from pathlib import Path

from control_data import DATA, answers, save


def questions():
    examples = [
        "$3.50/lb", "$12/lb", "20 mb/sec", "100 m/sec", "60 rev/sec",
        "30 kg/lb", "5 kg at $2/lb", "sin -30 deg",
    ]
    rows = (DATA / "corpus/corpus.jsonl").read_text().splitlines()
    for line in rows:
        if line.strip():
            row = json.loads(line)
            if row["domain"] in {"price per unit", "speed"}:
                examples.append(row["query"])
    for text in dict.fromkeys(examples):
        for suffix in [" - 10%", " + 8%", " - 2", " + 10", " 5"]:
            yield {"text": text + suffix}


if __name__ == "__main__":
    queries = list(questions())
    cache = Path("suffix-reference.json")
    if not cache.exists():
        save(cache, list(zip(queries, answers("latest-jvm", queries), strict=True)))
    recorded = json.loads(cache.read_text())
    if queries != [q for q, _ in recorded]:
        raise ValueError("Use a new folder for the new set of suffixes")
    differences = []
    for (q, before), after in zip(recorded, answers("latest", queries), strict=True):
        if before != after:
            differences.append((q, before, after))
    save(Path("suffix-differences.json"), differences)
    print(len(differences), "differences among", len(queries), "rate suffixes")
    for q, old, new in differences:
        print(q["text"])
        for response in [old, new]:
            print(" ", response.get("parsed", {}).get("text", response.get("error")),
                  [row["text"] for row in response.get("answers", [])])
