from pickrows import rows
from pathlib import Path
import sys, gzip, json
import os, re, subprocess

t = Path.cwd()
os.environ["RATES"] = str(
    Path(__file__).resolve().parents[1] / "data/corpus/rates-usd.json"
)
parts = []
for i, r, a, b in rows(sys.argv[1]):
    m = re.fullmatch(r"\((.*)\) / (\d+)", r["text"])
    if not m or not b.get("answers"):
        continue
    # Even with identical values a missing target can change learned units.
    if a.get("answers") == b["answers"] and a.get("units") == b.get("units"):
        continue
    parts.append((i, r, b, m[1], m[2]))


def run(binary, qs):
    raw = b"".join(json.dumps(x).encode() + b"\n" for x in qs)
    return list(
        map(json.loads, subprocess.check_output([t / binary], input=raw).splitlines())
    )


single = [dict(r, text=q) for i, r, b, q, n in parts]
old = run("latest-jvm", single)
new = run("latest", single)
typed = [
    dict(r, text="(" + o.get("parsed", {}).get("text", "") + ") / " + n)
    for (i, r, b, q, n), o in zip(parts, old)
]
explicit = run("latest-jvm", typed)
with gzip.open(t / "grouped.json.gz", "wt") as f:
    for (i, r, b, q, n), x, y, z, req in zip(
        parts, old, new, explicit, typed, strict=True
    ):
        print(json.dumps([i, r, x, y, z, req], ensure_ascii=False), file=f)
retyped = run("latest", typed)
edits = [
    dict(r, text=r["text"] + " " + k["text"])
    for i, r, b, q, n in parts
    for k in b["buttons"]
]
results = iter(run("latest", edits))
with gzip.open(t / "grouped_edits.json.gz", "wt") as f:
    for (i, r, b, q, n), z in zip(parts, retyped, strict=True):
        print(
            json.dumps(
                [i, z, [[k, next(results)] for k in b["buttons"]]], ensure_ascii=False
            ),
            file=f,
        )
