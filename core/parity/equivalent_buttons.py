"""Validate button spelling changes, then classify them without a replay per query."""

from pathlib import Path
import json
import re
from decimal import Decimal, ROUND_HALF_UP, localcontext
from control_data import changes, answers

root = Path.cwd()
cache = root / "equivalent_buttons.json"
reason = (
    "Button order and unit keys, parsed line, menus, answers, copies, history and scores are unchanged. "
    "The new spelling was replayed in the same context and selected precisely this unit."
)


def signature(probe):
    return json.dumps(probe, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def probes(request, old, new):
    a, b = old.get("buttons"), new.get("buttons")
    if not a or not b or a == b or len(a) != len(b) or {**old, "buttons": b} != new:
        return []
    if any({**x, "text": y["text"]} != y for x, y in zip(a, b)):
        return []
    answers = new.get("answers", [])
    starter = not answers or answers[0]["kind"] == "Number"
    prefix = "1" if starter else request["text"].rstrip()
    base = None if starter else new["parsed"]["text"]
    edits = []
    for x, y in zip(a, b):
        if x == y:
            continue
        if not y["text"].strip():
            return []
        trial = {**request, "text": prefix + " " + y["text"]}
        if starter:
            # Number buttons test a unit in isolation. The original request's
            # span selections belong to the expression, not the isolated unit.
            trial.pop("picks", None)
        edits.append([trial, base, y["key"], x["text"]])
    return edits


extra_reason = (
    "The previous row omitted attainable conversions. All previous buttons remain in order, "
    "and only targets already displayed as answers may be added or relabelled. Replaying each changed edit "
    "preserves the parsed amount and reproduces the displayed unit and number."
)


def added_targets(request, old, new):
    before, after = old.get("buttons"), new.get("buttons")
    if not isinstance(before, list) or not after or len(after) <= len(before):
        return []
    if {**old, "buttons": after} != new or not new.get("answers"):
        return []
    if len({b["key"] for b in after}) != len(after):
        return []
    prior = {b["key"] for b in before}
    retained = [b for b in after if b["key"] in prior]
    if [b["key"] for b in retained] != [b["key"] for b in before]:
        return []
    if any({**x, "text": y["text"]} != y for x, y in zip(before, retained)):
        return []
    displayed = {a["key"]: a["number"] for a in new["answers"] if a.get("key")}
    changes = []
    for button in after:
        key = button["key"]
        if button in before:
            continue
        if key not in displayed or not button["text"].strip():
            return []
        trial = {**request, "text": request["text"].rstrip() + " " + button["text"]}
        changes.append([trial, new["parsed"]["text"], key, displayed[key]])
    return changes


# The exceptional proof carries the whole original target answer as
# well as the complete request. It cannot be reused for changed results.
verified = set()


def target_answer(probe, result):
    targets = [a for a in result.get("answers", []) if a.get("key") == probe[2]]
    return targets[0] if len(targets) == 1 else None


def precise_value(a):
    values = [
        entry["text"]
        for entry in a.get("precise", [])
        if entry["way"] == "Precise" and entry["digits"] == 100
    ]
    return values[0] if len(values) == 1 else None


def same_product(probe, answer, replayed):
    # A × ((B+C) ÷ D) = A × (B+C) ÷ D for positive scalars.
    # Require all four positive decimal amounts with simple unit names,
    # a unit conversion, and every target answer field exactly equal.
    if not answer or not precise_value(answer) or not probe[1]:
        return False
    atom = r"[1-9][0-9]* [^\W\d_]+(?:·[^\W\d_]+)*"
    match = re.fullmatch(
        f"({atom}) × [(]([(]{atom} [+] {atom}[)]) ÷ ({atom})[)]", probe[1]
    )
    if not match or not replayed.get("answers") or replayed["answers"][0] != answer:
        return False
    a, b, d = match.groups()
    return replayed["parsed"]["text"].startswith(f"{a} × {b} ÷ {d} → ")


def same_precision(answer, replayed):
    # The main conversion can show more digits than a secondary answer.
    if not answer or not precise_value(answer) or not replayed.get("answers"):
        return False
    actual = replayed["answers"][0]
    n, m = answer["number"], actual["number"]
    if not all(re.fullmatch(r"[0-9]+[.,][0-9]+", t) for t in (n, m)):
        return False
    if len(n) >= len(m) or len(m) > 25:
        return False
    if not re.fullmatch(r"[0-9]{1,30}[.,][0-9]{1,101}", precise_value(answer)):
        return False
    with localcontext() as ctx:
        ctx.prec = 110
        value = Decimal(precise_value(answer).replace(",", "."))
        for text in (n, m):
            expected = Decimal(text.replace(",", "."))
            if value.quantize(expected, rounding=ROUND_HALF_UP) != expected:
                return False
    changed = {"number", "text", "label", "numbers", "copies"}
    if {**answer, **{k: actual[k] for k in changed}} != actual:
        return False
    if answer["numbers"] != [{"start": 0, "end": len(n)}] or actual["numbers"] != [
        {"start": 0, "end": len(m)}
    ]:
        return False
    for field in ("text", "label"):
        if (
            not answer[field].startswith(n)
            or actual[field] != m + answer[field][len(n) :]
        ):
            return False
    if len(answer["copies"]) != len(actual["copies"]):
        return False
    for before, after in zip(answer["copies"], actual["copies"]):
        if not all(before[field].startswith(n) for field in ["text", "shown"]):
            return False
        if {
            **before,
            **{field: m + before[field][len(n) :] for field in ("text", "shown")},
        } != after:
            return False
    return True


def stored(probe, result):
    return signature([probe, target_answer(probe, result)]) in verified


checked = set()
additions = set()
if cache.is_file():
    entries = json.loads(cache.read_text())
    verified.update(map(signature, entries.get("verified", [])))
    checked.update(map(signature, entries["probes"]))
    additions.update(map(signature, entries.get("extra_probes", [])))


def omitted_targets(request, old, new):
    trials = added_targets(request, old, new)
    return bool(trials) and all(
        signature(probe) in additions or stored(probe, new) for probe in trials
    )


def classify_button(request, old, new):
    trials = probes(request, old, new)
    return bool(trials) and all(
        signature(probe) in checked or stored(probe, new) for probe in trials
    )


def shared_buttons(request, old, new):
    """A shared symbol and a separate, verified button edit can coincide."""
    if old.get("buttons") == new.get("buttons") or old.get("languages") == new.get(
        "languages"
    ):
        return False
    from shared_symbols import shared

    # The symbol proof must account for every difference apart from
    # the row. The button proof is then checked with only that row changed.
    translated = {**new, "buttons": old.get("buttons")}
    return shared(request, old, translated) and (
        classify_button(request, translated, new)
        or omitted_targets(request, translated, new)
    )


def valid(probe, response):
    _, base, key, _ = probe
    if response.get("error") or not response.get("answers"):
        return False
    if base is None:
        return response.get("units") == [key]
    line = response["parsed"]["text"]
    return (
        line.startswith((base + " → ", base + " ← "))
        and response["answers"][0].get("key") == key
    )


def candidates(source):
    from shared_symbols import shared
    from known import lang_order
    from equivalent_dates import button_candidates
    from menu_fixes import correction

    for _, request, old, new in changes(
        source, lambda _, kind, fields: any(k.startswith(".buttons") for k in fields)
    ):
        if old.get("buttons") == new.get("buttons"):
            continue
        if old.get("languages") != new.get("languages"):
            # Check evidence with exactly the original row of buttons,
            # then check that row with the corrected evidence.
            translated = {**new, "buttons": old.get("buttons")}
            if shared(request, old, translated) or lang_order(request, old, translated):
                old = translated
        if old.get("menus") != new.get("menus"):
            translated = {**new, "buttons": old.get("buttons")}
            if correction(request, old, translated):
                old = translated
        yield request, old, new
    yield from button_candidates(source)


def refresh(source, runner):
    unique, extra, rows = {}, {}, []
    targets, proofs = {}, []
    for triple in candidates(source):
        a = {signature(p): p for p in probes(*triple)}
        b = {signature(p): p for p in added_targets(*triple)}
        for label, probe in {**a, **b}.items():
            targets[label] = target_answer(probe, triple[2])
        unique.update(a)
        extra.update(b)
        rows.append((tuple(a), tuple(b)))
    trials = sorted(
        [*unique.values(), *extra.values()],
        key=lambda p: signature([p[0].get("active"), p[0].get("shown")]),
    )
    passed = []
    more = []
    for start in range(0, len(trials), 128):
        batch = trials[start : start + 128]
        outcomes = answers(runner, [p[0] for p in batch])
        for p, response in zip(batch, outcomes, strict=True):
            if valid(p, response):
                if signature(p) in unique:
                    passed.append(p)
                if signature(p) in extra:
                    if response["answers"][0]["number"] == p[3]:
                        more.append(p)
                    elif same_precision(targets[signature(p)], response):
                        proofs.append([p, targets[signature(p)]])
            elif signature(p) in unique and same_product(
                p, targets[signature(p)], response
            ):
                proofs.append([p, targets[signature(p)]])
    verified.clear()
    verified.update(map(signature, proofs))
    checked.clear()
    checked.update(map(signature, passed))
    additions.clear()
    additions.update(map(signature, more))
    tmp = cache.with_suffix(".partial")
    tmp.write_text(
        json.dumps(
            {
                "verified_reason": "A product with one division was reassociated without changing any target answer field. Or the primary result shows more digits, each display rounds the same 100-digit copy and all other target fields agree.",
                "verified": proofs,
                "reason": reason,
                "probes": passed,
                "extra_reason": extra_reason,
                "extra_probes": more,
            },
            ensure_ascii=False,
            indent=1,
        )
        + "\n"
    )
    tmp.replace(cache)
    proved = {signature(p) for p, a in proofs}
    ok, added = checked | proved, additions | proved
    accepted = sum(bool(a) and all(p in ok for p in a) for a, b in rows)
    corrected = sum(bool(b) and all(p in added for p in b) for a, b in rows)
    print(
        f"{len(passed)} of {len(unique)} distinct spelling probes and {len(more)} of {len(extra)} extra targets verified."
    )
    print(f"{len(proofs)} additional fully checked target comparisons.")
    print(f"{accepted} accepted, {corrected} old bugs in {len(rows)} button-only rows")
