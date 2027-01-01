"""Cross-check arithmetic for a new interpretation of generated fragments.

Only the displayed formula is supplied to the other evaluator. It must reproduce
the entire list of answer records, including exact, precise and copy forms.
"""
from pathlib import Path
import json

from batches import sections
from control_data import answers, save
from pickrows import rows

cache = Path("formulas.json")


def identity(req, response):
    return json.dumps(
        [req, response], ensure_ascii=False, sort_keys=True, separators=(",", ":")
    )


def verify():
    pairs = [
        (req, new)
        for i, req, old, new in rows("results")
        if sections[i - 1] == "generated"
        and new.get("answers")
        and new["answers"] != old.get("answers")
        and new["parsed"]["text"] != old.get("parsed", {}).get("text")
    ]
    formulas = [dict(req, text=new["parsed"]["text"]) for req, new in pairs]
    results = answers("latest-jvm", formulas)
    verified = [
        (req, new)
        for (req, new), response in zip(pairs, results, strict=True)
        if response.get("answers") == new["answers"]
        and response["parsed"]["text"] == new["parsed"]["text"]
    ]
    print(f"Explicit reading verified for {len(verified)} of {len(pairs)} formulas")
    save(cache, verified)


def visible(req, old, new):
    return (
        new.get("answers") and old.get("answers") != new["answers"]
        and identity(req, new) in checked
    )


if __name__ == "__main__":
    verify()
else:
    checked = {identity(*pair) for pair in json.loads(cache.read_text())} if cache.exists() else set()
