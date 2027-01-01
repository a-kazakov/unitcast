"""An explicit question disambiguates the unit before a locative ending."""

import json
from pathlib import Path

path = Path(__file__).with_suffix(".json")


def regenerate(queries, oracle):
    from control_data import batch_rows

    ids = []
    with open(queries) as f:
        for i, line in enumerate(f, 1):
            if "1 milde kaç km var" not in line:
                continue
            q = json.loads(line)
            if (
                q.get("text") == "1 milde kaç km var"
                and q.get("active") == ["tr"]
                and "shown" not in q
            ):
                ids.append((i, q))
    assert len(ids) == 1
    i, req = ids[0]
    old = dict(batch_rows(Path(oracle), {i}))[i]
    assert old["languages"] == ["tr"] and old["answers"][0]["text"] == "1,61 km"
    path.write_text(json.dumps([req, old], ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    regenerate("queries.jsonl", "reference")


control, answer = json.loads(path.read_text())


def qualified(req, old, new):
    if (
        req.get("text") != control["text"]
        or {**req, "active": ["tr"]} != control
        or new != answer
    ):
        return False
    if req.get("active") == ["en", "tr"]:
        return old == {
            "buttons": None,
            "error": {"reason": "IncompatibleUnits", "span": {"start": 0, "end": 18}},
        }
    if req.get("active") == ["tr", "en"]:
        return old == {**answer, "language_scores": "", "languages": []}
    return False
