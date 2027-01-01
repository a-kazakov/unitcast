"""Replay independent batches on the host, one immutable reader per active language list."""

from concurrent.futures import ThreadPoolExecutor
from itertools import islice
from pathlib import Path
from batches import batches, first_batch, sections
import json, hashlib, subprocess, os

results = Path("results")
results.mkdir(exist_ok=True)
binary = Path("latest").absolute()
signature = {}
for name in ["queries.jsonl", "sections.txt", "rates-usd.json", "latest"]:
    with open(name, "rb") as file:
        signature[name] = hashlib.file_digest(file, "sha256").hexdigest()
marker = results / "signature.json"
if marker.exists() and json.loads(marker.read_text()) != signature:
    raise ValueError("Move results aside before replaying changed inputs")
marker.write_text(json.dumps(signature))


def replay(start):
    path = results / f"{start:07}.gz"
    if path.exists():
        return
    count = min(first_batch if not start else 10000, len(sections) - start)
    with open("queries.jsonl", "rb") as stream:
        payload = b"".join(islice(stream, start, start + count))
    tmp = path.with_suffix(".partial")
    with tmp.open("wb") as out, path.with_suffix(".log").open("w") as log:
        with subprocess.Popen(
            ["gzip", "-1"], stdin=subprocess.PIPE, stdout=out
        ) as encoder:
            try:
                subprocess.run(
                    [binary],
                    input=payload,
                    stdout=encoder.stdin,
                    stderr=log,
                    check=True,
                )
            finally:
                encoder.stdin.close()
            if encoder.wait():
                raise RuntimeError(f"compression failed at {start}")
    tmp.replace(path)
    print(start, count, flush=True)


with ThreadPoolExecutor(max_workers=int(os.environ.get("REPLAY_WORKERS", "2"))) as pool:
    list(pool.map(replay, batches()))
