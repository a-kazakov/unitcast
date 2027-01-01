from sources import corpus as english
import json, gzip, itertools, copy
from pathlib import Path
from shared_symbols import inventory, shared

p = Path.cwd()
f = p / "alias_menu.json"


def build():
    oracle = p / "reference"
    aliases = inventory["new_aliases"]
    corpus = {}
    pending = {}
    for batch in sorted((p / "results").glob("*.json.gz")):
        for row in gzip.open(batch):
            i, r, a, b = json.loads(row)
            if len(r.get("active", [])) != 2 or set(r) != {"active", "text"}:
                continue
            if not any("in" in aliases.get(l, []) for l in r["active"]):
                continue
            if a.get("answers") != b.get("answers"):
                continue
            if any(
                "~in=" in x and x not in a.get("readings", [])
                for x in b.get("readings", [])
            ):
                pending[r["text"]] = True
    for i, line in enumerate(open(p / "queries.jsonl"), 1):
        q = json.loads(line)
        if q["text"] not in pending or set(q) != set(("text", "active")):
            continue
        if set(q.get("active", [])) not in [{"en", "am"}, {"en", "as"}, {"en", "az"}]:
            continue
        start = (i - len(english) - 1) // 10000 * 10000 + len(english)
        corpus.setdefault(start, {})[i] = q
    groups = {}
    for start, indices in corpus.items():
        for i, row in enumerate(gzip.open(oracle / f"{start:07}.gz"), start + 1):
            if i not in indices:
                continue
            q = indices[i]
            a = json.loads(row)
            if a.get("answers"):
                groups.setdefault(q["text"], []).append([i, q["active"], a])
    f.write_text(json.dumps(groups, ensure_ascii=False))


if __name__ == "__main__":
    build()
controls = json.loads(f.read_text())


def extra_alias(req, old, new):
    if (
        set(req) != {"active", "text"}
        or not new.get("answers")
        or not old.get("answers")
    ):
        return
    if len(req["active"]) != 2 or "en" not in req["active"]:
        return
    languages = inventory["new_aliases"]
    if not any("in" in languages.get(l, []) for l in req["active"]):
        return
    if not any(
        c == new or shared(req, c, new)
        for _, codes, c in controls.get(req["text"], [])
        if codes.index("en") == req["active"].index("en")
    ):
        return
    extra = [m for m in new["menus"] if m not in old["menus"]]
    if len(extra) != 1:
        return
    [menu] = extra
    w = menu["span"]
    if (
        req["text"]
        .encode("utf-16-le")[2 * w["start"] : 2 * w["end"]]
        .decode("utf-16-le")
        != "in"
    ):
        return
    word = "~in=ahead-before+in"
    if menu["selected"] != word or {o["reading"] for o in menu["options"]} != {
        word,
        "1*inch^1",
    }:
        return
    key = f"{w['start']}:{w['end']}:{word}:default"
    score = "1.0\t1798608960000\t" + word
    restored = copy.deepcopy(new)
    if (
        key not in restored["readings"]
        or word not in restored["units"]
        or score not in restored["scores"].splitlines()
    ):
        return
    if restored["history"].split("\t")[2:] != restored["readings"]:
        return
    restored["menus"].remove(menu)
    restored["readings"].remove(key)
    restored["units"].remove(word)
    restored["scores"] = "\n".join(
        s for s in restored["scores"].splitlines() if s != score
    )
    restored["history"] = "\t".join(
        restored["history"].split("\t")[:2] + restored["readings"]
    )
    return old == restored or shared(req, old, restored)
