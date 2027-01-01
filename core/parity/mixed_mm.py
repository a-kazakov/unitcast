import gzip, json, subprocess
from pathlib import Path

p = Path.cwd()
queries = []
for batch in sorted((p / "results").glob("*.json.gz")):
    for line in gzip.open(batch):
        n, r, a, b = json.loads(line)
        if not (
            r["text"] == "55 gal / 1000 ft^2 in mm"
            and len(a.get("answers", [])) == 3
            and len(b.get("answers", [])) == 2
        ):
            continue
        for val in ["1*millimeter^1", "1*megameter^1"]:
            queries.append(dict(r, picks=[f"22:24:{val}"]))
out = subprocess.run(
    [p / "latest-jvm"],
    input=b"".join(json.dumps(r).encode() + b"\n" for r in queries),
    stdout=subprocess.PIPE,
    check=True,
).stdout.splitlines()
with gzip.open(p / "mixed_mm.json.gz", "wt") as f:
    for r, ans in zip(queries, out, strict=True):
        print(json.dumps([r, json.loads(ans)]), file=f)
print(
    [
        (
            q["picks"],
            json.loads(o).get("readings"),
            [a["text"] for a in json.loads(o).get("answers", [])],
        )
        for q, o in zip(queries, out)
    ][:2]
)
