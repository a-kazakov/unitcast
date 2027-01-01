"""Only an explicit incompatible_units row can override the old Syntax diagnostic."""

from pathlib import Path
import gzip, json

t = Path.cwd()
corpus = Path(__file__).resolve().parents[1] / "data/corpus/corpus.jsonl"


def build():
    controls = {}
    expected = {
        row["query"]
        for row in map(json.loads, corpus.open())
        if row.get("error") == "incompatible_units"
    }
    with gzip.open(t / "reference/0000000.gz") as f, (t / "queries.jsonl").open() as requests:
        for old, request in zip(map(json.loads, f), map(json.loads, requests)):
            text = request["text"]
            if text in expected and old.get("error", {}).get("reason") == "IncompatibleUnits":
                controls[text] = old["error"]
    return controls


controls = build()


def bilingual_error(r, a, b):
    if (
        set(a) != set(b)
        or set(a) != {"buttons", "error"}
        or a["buttons"] != b["buttons"]
        or set(r) != {"text", "active"}
    ):
        return
    if (
        len(r["active"]) != 2
        or "en" not in r["active"]
        or a["error"]["reason"] != "Syntax"
        or controls.get(r["text"]) != b["error"]
    ):
        return
    span = a["error"]["span"]
    return 0 <= span["start"] < span["end"] <= len(r["text"].encode("utf-16-le")) // 2
