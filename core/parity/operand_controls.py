from pathlib import Path
import json, sys, gzip, re, subprocess, os, itertools, collections

t = Path.cwd()
from sources import languages, data

bank = {k: set(v) for k, v in languages.items()}
sections = (t / "sections.txt").read_text().splitlines()
matches = {}
requests = []
for batch in sorted((t / "results").glob("*.json.gz")):
    for line in gzip.open(batch):
        i, r, a, b = json.loads(line)
        if (
            sections[i - 1] not in ("soup", "generated")
            or "error" not in a
            or "error" not in b
        ):
            continue
        q = r["text"]
        code = r.get("active", ["en"])[0]
        reasons = {x["error"]["reason"] for x in [a, b]}
        if reasons == {"Incomplete", "IncompatibleUnits"} and re.match(
            r"^[0-9]+ \+ ", q
        ):
            n, part = q.split(" + ", 1)
            if part not in bank[code]:
                continue
            items = [part, n + " + (" + part + ")"]
            mode = "sum"
        elif reasons <= {
            "UnknownWord",
            "MissingOperator",
            "Syntax",
            "IncompatibleUnits",
            "InvalidNumber",
        }:
            pair = next(
                (
                    (q[: m.start()], q[m.end() :])
                    for m in re.finditer(" ", q)
                    if q[: m.start()] in bank[code] and q[m.end() :] in bank[code]
                ),
                None,
            )
            if not pair:
                continue
            items = list(pair)
            mode = "pair"
        else:
            continue
        matches[i] = (r, len(requests), mode)
        requests.extend([{**r, "text": p} for p in items])
(t / "operand_index.json").write_text(json.dumps(matches, ensure_ascii=False))
raw = b"".join(json.dumps(r, ensure_ascii=False).encode() + b"\n" for r in requests)
(t / "operand_queries").write_bytes(raw)
print(len(requests), flush=True)
os.environ["RATES"] = str(data / "corpus/rates-usd.json")
for bin in ["latest-jvm", "latest"]:
    with gzip.open(t / ("operand-" + bin + ".gz"), "wb") as f:
        out = subprocess.run([t / bin], check=True, input=raw, stdout=subprocess.PIPE)
        f.write(out.stdout)
