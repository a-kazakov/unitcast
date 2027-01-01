"""Omit a menu only when every alternative fails in both implementations."""

import json
import sys
from pathlib import Path
from control_data import changes, answers, save

cache = Path("unavailable_choices.json")


def signature(request):
    return json.dumps(
        request, ensure_ascii=False, sort_keys=True, separators=(",", ":")
    )


verified = (
    {signature(q) for q in json.loads(cache.read_text())} if cache.exists() else set()
)


def trials(request, old, new):
    if (
        request.get("picks")
        or not old.get("answers")
        or not old.get("menus")
        or "menus" not in new
    ):
        return []
    retained = old["menus"].copy()
    readings = old["readings"].copy()
    fields = old["history"].split("\t")
    if fields[2:] != readings:
        return []
    checks = []
    for menu in old["menus"]:
        if menu in new["menus"]:
            continue
        span = menu["span"]
        prefix = f"{span['start']}:{span['end']}:"
        selected = menu["selected"]
        saved = prefix + selected + ":default"
        if readings.count(saved) != 1:
            return []
        options = [o["reading"] for o in menu["options"]]
        if len(set(options)) < 2 or selected not in options:
            return []
        retained.remove(menu)
        readings.remove(saved)
        for alternate in options:
            if alternate != selected:
                checks.append({**request, "picks": [prefix + alternate]})
    # An unavailable menu must be the entire difference, down to
    # the selected reading in history and the scores learned from it.
    if {
        **old,
        "menus": retained,
        "readings": readings,
        "history": "\t".join(fields[:2] + readings),
    } != new:
        return []
    return checks


def unavailable_choices(request, old, new):
    required = trials(request, old, new)
    return bool(required) and all(signature(q) in verified for q in required)


def refresh(source):
    from menu_fixes import correction
    from case_alias import case_alias, restricted

    cases = {}
    for _, request, old, new in changes(
        source, lambda _text, _kind, fields: any(k.startswith(".menus") for k in fields)
    ):
        checks = trials(request, old, new)
        if checks and not any(
            rule(request, old, new) for rule in (correction, case_alias, restricted)
        ):
            cases.update((signature(q), q) for q in checks)
    requests = list(cases.values())
    accepted = []
    for start in range(0, len(requests), 1024):
        group = requests[start : start + 1024]
        reference = answers("latest-jvm", group)
        current = answers("latest", group)
        for request, left, right in zip(group, reference, current, strict=True):
            if all(
                row.get("error", {}).get("reason")
                in {"MissingOperator", "IncompatibleUnits", "Syntax"}
                and not row.get("answers")
                for row in (left, right)
            ):
                accepted.append(request)
    save(cache, accepted)
    print(
        f"{len(accepted)} of {len(requests)} missing choices rejected in both implementations"
    )


if __name__ == "__main__":
    refresh(Path(sys.argv[1] if len(sys.argv) > 1 else "results"))
