"""Check missing destinations against an independent reading of the same places."""

import json
from control_data import WORK, REFERENCE, answers, batch_rows, save
from equivalent_dates import key

# Each of these places has two readings in this context. Only the language
# evidence depends on which of the two languages comes first.
queries = {"3 pm Columbus in London", "3 pm in Portland", "3 pm Portland in Birmingham"}

# These questions explicitly supply both the clock and its destination.
# Replace just the question words with the conversion sign. Both engines
# must agree on every field, including copies, source spans and scores.
questions = {
    "ነገ ከቀኑ 9 ሰዓት ስንት ሰዓት ነው በዱባይ": ("am", "ስንት ሰዓት ነው በ", "IncompatibleUnits"),
    "15:00 بتوقيت طوكيو كم الساعة في نيويورك": (
        "ar",
        "كم الساعة في ",
        "IncompatibleUnits",
    ),
    "а 7 гадзіне вечара колькі часу ў Нью-Ёрку": (
        "be",
        "колькі часу ў ",
        "UnknownWord",
    ),
    "ve 3 odpoledne kolik je hodin v Aténách": (
        "cs",
        "kolik je hodin v ",
        "IncompatibleUnits",
    ),
    "reggel 9-kor Londonban hány óra van most New Yorkban": (
        "hu",
        "hány óra van most ",
        "Syntax",
    ),
    "15:00 po tokijskom vremenu koliko je sati u Čikagu": (
        "sr",
        "koliko je sati u ",
        "IncompatibleUnits",
    ),
}


def explicit_destinations(requests):
    recorded = dict(batch_rows(REFERENCE, set(requests)))
    trials = []
    for i, request in requests.items():
        text = request["text"]
        code, phrase, reason = questions[text]
        old = recorded[i]
        if (
            request.get("active") != [code]
            or old.get("error", {}).get("reason") != reason
        ):
            continue
        control = dict(request, text=text.replace(phrase, "→ "))
        trials.append((request, old, control))
    edits = [control for _, _, control in trials]
    for (request, old, control), reference, actual in zip(
        trials, answers("latest-jvm", edits), answers("latest", edits), strict=True
    ):
        if reference != actual or not reference.get("answers"):
            continue
        query, separator, entry = reference["history"].partition("\t")
        if separator and query == control["text"]:
            expected = dict(reference, history=request["text"] + separator + entry)
            yield key(request), [old, expected]


def controls():
    spoken = {}
    candidates = queries.union(questions)
    with (WORK / "queries.jsonl").open() as rows:
        indexes = {}
        for i, row in enumerate(rows, 1):
            if not any(text in row for text in candidates):
                continue
            request = json.loads(row)
            if request["text"] in questions:
                spoken[i] = request
                continue
            if set(request) != {"text", "active"} or request["text"] not in queries:
                continue
            indexes[request["text"], tuple(request["active"])] = i
    yield from explicit_destinations(spoken)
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
