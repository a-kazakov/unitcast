"""Supplement a frozen recording without changing any of its batch boundaries.

Compare every field when a sign, percentage or unsigned amount follows a
price or speed. Keep every disagreement for inspection, including errors.
"""
import json
from decimal import Decimal
from compare import diff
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


def explained(q, before, after):
    if all(set(r) == {"error", "buttons"} and
           r["error"]["reason"] in {"Syntax", "MissingOperator", "IncompatibleUnits"} and
           0 <= r["error"]["span"]["start"] < r["error"]["span"]["end"] <= len(q["text"])
           for r in (before, after)):
        return True
    if q["text"] == "$3/lb in eur 5":
        return list(diff(before, after)) == [(".buttons[].text", "metric tons", "t")]
    if q["text"] == "5 kg at $3/L 5" and before.get("error", {}).get("reason") == "MissingOperator":
        # L before a number is also a currency symbol. The printed reading
        # prices five kilograms and then divides by five lempiras.
        data = json.loads((DATA / "corpus/rates-usd.json").read_text(), parse_float=Decimal)
        value = str(3 * data["usd"]["hnl"])
        return (
            after.get("parsed", {}).get("text") == "5 kilograms × 3 USD/kilogram ÷ 5 HNL"
            and [a["text"] for a in after["answers"]] == [value]
            and [c["text"] for c in after["answers"][0]["copies"]] == [value]
        )
    return False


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
    unresolved = [d for d in differences if not explained(*d)]
    print(len(unresolved), "open")
    for q, old, new in unresolved:
        print(q["text"])
        for response in [old, new]:
            print(" ", response.get("parsed", {}).get("text", response.get("error")),
                  [row["text"] for row in response.get("answers", [])])
    if unresolved:
        raise SystemExit(1)
