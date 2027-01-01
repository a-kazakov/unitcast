"""Incompatibility proof for a scalar added to a complete conversion or price."""

from control_data import WORK as root, answers, changes, save
import gzip, json, re, sys

cache = root / "printed_sum_pairs.json"


def key(request):
    return json.dumps(request, sort_keys=True, ensure_ascii=False)


pairs = (
    {key(q): (a, b) for q, a, b in json.loads(cache.read_text()).values()}
    if cache.exists()
    else {}
)


def printed_sum(request, old, new):
    return pairs.get(key(request)) == (old, new)


def build(source):
    from operands import rejected

    rows = {}
    for i, r, a, b in changes(
        source, lambda _, kind, fields: kind == "Incomplete/IncompatibleUnits"
    ):
        if (
            set(a) != set(b)
            or set(a) != {"buttons", "error"}
            or a["buttons"] != b["buttons"]
        ):
            continue
        if (
            a["error"]["reason"] != "Incomplete"
            or b["error"]["reason"] != "IncompatibleUnits"
        ):
            continue
        if rejected(r, a, b):
            continue
        m = re.fullmatch(r"([0-9]+) \+ (.+)", r["text"])
        if not m:
            continue
        end = len(r["text"].encode("utf-16-le")) // 2
        if a["error"]["span"]["end"] != end:
            continue
        if not all(
            0 <= d["error"]["span"]["start"] < d["error"]["span"]["end"] <= end
            for d in [a, b]
        ):
            continue
        if (
            b["error"]["span"]["start"] != 0
            or b["error"]["span"]["end"] <= len(m[1]) + 3
        ):
            continue
        rows[i] = (r, a, b, m[1], dict(r, text=m[2]))
    print(len(rows), "candidates", flush=True)
    sub = [q for *_, q in rows.values()]
    tests = {}
    for (i, (r, a, b, n, q)), x, y in zip(
        rows.items(), answers("latest-jvm", sub), answers("latest", sub), strict=True
    ):
        if x != y or not x.get("answers") or not x["answers"][0].get("key"):
            continue
        printed = x["parsed"]["text"]
        if printed == q["text"]:
            continue
        tests[i] = [r, a, b, q, x, dict(r, text=n + " + (" + printed + ")")]
    print(len(tests), "agreed expressions", flush=True)
    trials = [v[-1] for v in tests.values()]
    checked = {}
    for (i, v), a, b in zip(
        tests.items(),
        answers("latest-jvm", trials),
        answers("latest", trials),
        strict=True,
    ):
        if (
            a.get("error", {}).get("reason")
            == b.get("error", {}).get("reason")
            == "IncompatibleUnits"
        ):
            checked[i] = [*v, a, b]
        else:
            print("not verified", i, v[-1]["text"], a.get("error"), b.get("error"))
    print(len(checked), "verified controls")
    with gzip.open(root / "printed_sum_controls.gz", "wt") as f:
        json.dump(checked, f, ensure_ascii=False)
    save(cache, {k: v[:3] for k, v in checked.items()})


if __name__ == "__main__":
    build(sys.argv[1] if len(sys.argv) > 1 else "results")
