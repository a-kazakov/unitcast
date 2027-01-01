"""Record the responses in resumable batches, with the corpus in the first batch."""

from pathlib import Path
import gzip, sys, subprocess, json, hashlib
from batches import first_batch, sections

dest = Path(sys.argv[1])
program = Path(sys.argv[2]).resolve()
dest.mkdir(exist_ok=True)
queries = Path("queries.jsonl")


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


signature = [
    digest(queries),
    digest(Path("sections.txt")),
    digest(program),
    Path("revision").read_text().strip(),
    digest(Path("rates-usd.json")),
]
marker = dest / "signature.json"
if marker.exists() and json.loads(marker.read_text()) != signature:
    sys.exit(f"Inputs changed. Move {dest} to a new name before recording.")
marker.write_text(json.dumps(signature))
with queries.open("rb", buffering=0) as stream, (dest / "time.log").open("ab") as err:
    count = len(sections)
    first = 0
    while first < count and (dest / f"{first:07}.gz").exists():
        first += 10000 if first else first_batch
    if first >= count:
        sys.exit(0)
    for _ in range(first):
        next(stream)
    with subprocess.Popen(
        [program], stdout=subprocess.PIPE, stderr=err, stdin=stream
    ) as p:
        i = first
        while i < count:
            path = dest / f"{i:07}.gz"
            n = min(count - i, 10000 if i else first_batch)
            with gzip.open(path.with_suffix(".partial"), "wb", compresslevel=2) as out:
                for j in range(n):
                    line = p.stdout.readline()
                    if not line.startswith(b"{"):
                        raise RuntimeError(f"Missing response {i+j+1}")
                    out.write(line)
            path.with_suffix(".partial").rename(path)
            i += n
            print(dest, i, flush=True)
        if p.stdout.read() or p.wait():
            raise RuntimeError("unexpected output or exit code")
