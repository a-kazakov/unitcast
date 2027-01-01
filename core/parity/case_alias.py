from control_data import DATA, WORK, answers, changes, save
import copy, re
from shared_symbols import shared

# The data explicitly reserves an uppercase symbol even if another
# meaning of the same letters is valid in lower case.
tables = DATA / "language"
aliases = {}
for code in ["es", "bs", "hr", "sr", "pl", "sl"]:
    for row in (tables / code / "names.txt").read_text().splitlines():
        name = row.split("|", 1)[0].lstrip("*=")
        for mark in re.findall(r"!!(KM|КМ|M)(?=,|\||$)", row):
            if name in ("nautical-mile", "BAM", "metric-horsepower"):
                aliases[code, mark.lower()] = "1*" + name + "^1"


def case_alias(req, a, b):
    if not a.get("answers") or a["answers"] != b.get("answers") or req.get("picks"):
        return
    removed = [x for x in a["readings"] if x not in b.get("readings", ())]
    if not removed or a["history"].split("\t")[2:] != a["readings"]:
        return
    clean = copy.deepcopy(a)
    for key in removed:
        match = re.fullmatch(r"(\d+):(\d+):1\*(kilo)?meter\^1:default", key)
        if not match:
            return
        start, end = map(int, match.groups()[:2])
        token = req["text"].encode("utf-16-le")[2 * start : 2 * end].decode("utf-16-le")
        if token not in ({"km", "км"} if match.group(3) else {"m"}):
            return
        wrong = {
            aliases[c, token] for c in req.get("active", []) if (c, token) in aliases
        }
        if len(wrong) != 1:
            return
        span = dict(start=start, end=end)
        if not any(x["source"] == span for x in a["parsed"]["segments"]):
            return
        menu = next((m for m in a["menus"] if m["span"] == span), None)
        if menu:
            if menu["selected"] != key.split(":")[2] or {
                o["reading"] for o in menu["options"]
            } != wrong | {menu["selected"]}:
                return
            clean["menus"].remove(menu)
        elif not any(
            s["source"] == span and "→" in a["parsed"]["text"][: s["printed"]["start"]]
            for s in a["parsed"]["segments"]
        ):
            return
        clean["readings"].remove(key)
    clean["history"] = "\t".join(a["history"].split("\t")[:2] + clean["readings"])
    return clean == b or shared(req, clean, b)


def restricted(req, a, b):
    if not a.get("answers") or req.get("picks") or a.get("answers") != b.get("answers"):
        return
    menus = a.get("menus", [])
    predicted = []
    changed = False
    for menu in menus:
        x, y = [menu["span"][k] for k in ("start", "end")]
        token = req["text"].encode("utf-16-le")[2 * x : 2 * y].decode("utf-16-le")
        bad = {
            aliases[c, token] for c in req.get("active", []) if (c, token) in aliases
        }
        eligible = {
            "m": {"1*meter^1", "1*minute^1"},
            "km": {"1*kilometer^1"},
            "км": {"1*kilometer^1"},
        }.get(token, set())
        if not bad or menu["selected"] not in eligible:
            predicted.append(menu)
            continue
        options = [o for o in menu["options"] if o["reading"] not in bad]
        if len(options) < 2:
            return
        changed |= len(options) < len(menu["options"])
        predicted.append({**menu, "options": options})
    fixed = {**a, "menus": predicted}
    return changed and (fixed == b or shared(req, fixed, b))


import json
from equivalent_buttons import probes, signature, valid

_alias_buttons = WORK / "case_alias_buttons.json"
_checked = (
    {signature(x) for x in json.loads(_alias_buttons.read_text())}
    if _alias_buttons.exists()
    else set()
)


def button_trials(q, a, b):
    if not b.get("buttons") or a.get("buttons") == b["buttons"]:
        return []
    translated = {**b, "buttons": a.get("buttons")}
    if not (case_alias(q, a, translated) or restricted(q, a, translated)):
        return []
    return probes(q, translated, b)


def alias_buttons(q, a, b):
    tests = button_trials(q, a, b)
    return tests and all(signature(x) in _checked for x in tests)


def verify(source):
    checks = []
    for _, q, a, b in changes(
        source,
        lambda _, kind, fields: kind == "metadata"
        and any(k.startswith(".buttons") for k in fields),
    ):
        checks.extend(button_trials(q, a, b))
    result = answers("latest", [p[0] for p in checks])
    passed = [p for p, r in zip(checks, result, strict=True) if valid(p, r)]
    save(_alias_buttons, passed)
    print("verified", len(passed), "of", len(checks))


if __name__ == "__main__":
    import sys

    verify(sys.argv[1] if len(sys.argv) > 1 else "results")
