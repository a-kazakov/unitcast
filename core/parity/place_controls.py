"""Check missing place targets with the identical query in reversed language order."""

import json
from control_data import WORK, REFERENCE, batch_rows, save
from equivalent_dates import key

# Each of these places has two readings in this context. Only the language
# evidence depends on which of the two languages comes first.
queries = {"3 pm Columbus in London", "3 pm in Portland", "3 pm Portland in Birmingham"}


def controls():
    with (WORK / "queries.jsonl").open() as rows:
        indexes = {}
        for i, row in enumerate(rows, 1):
            if not any(text in row for text in queries):
                continue
            request = json.loads(row)
            if set(request) != {"text", "active"} or request["text"] not in queries:
                continue
            indexes[request["text"], tuple(request["active"])] = i
    recorded = dict(batch_rows(REFERENCE, set(indexes.values())))
    for query in sorted(queries):
        source = indexes.get((query, ("sl", "en")))
        control = indexes.get((query, ("en", "sl")))
        if source is None or control is None:
            continue
        one = recorded[source]
        both = recorded[control]
        if (
            one == both
            or len(one.get("answers", [])) != 1
            or len(both.get("answers", [])) != 2
        ):
            continue
        if one["many_targets"] or not both["many_targets"]:
            continue
        if one["answers"][0]["text"] != both["answers"][0]["text"]:
            continue
        if one["languages"] != ["en"] or both["languages"]:
            continue
        expected = dict(
            both, languages=one["languages"], language_scores=one["language_scores"]
        )
        if one.keys() == expected.keys() and {
            k for k in expected if expected[k] != one[k]
        } == {"parsed", "answers", "many_targets"}:
            yield key(dict(text=query, active=["sl", "en"])), [one, expected]


if __name__ == "__main__":
    records = dict(controls())
    save(WORK / "place_controls.json", records)
    print("verified", len(records), "place controls")
