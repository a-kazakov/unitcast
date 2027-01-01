"""Only an explicit incompatible_units row can override the old Syntax diagnostic."""

from pathlib import Path
import gzip, json

t = Path.cwd()
corpus = Path(__file__).resolve().parents[1] / "data/corpus/corpus.jsonl"


def build():
    controls = {}
    with gzip.open(t / "reference/0000000.gz") as f:
        for row, old in zip(corpus.open(), f):
            row = json.loads(row)
            old = json.loads(old)
            if (
                row.get("error") == "incompatible_units"
                and old.get("error", {}).get("reason") == "IncompatibleUnits"
            ):
                controls[row["query"]] = old["error"]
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
