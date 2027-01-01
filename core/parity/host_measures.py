"""Compare first Engine construction, answer + buttons, steady queries, peak RSS using one worker."""

from pathlib import Path
import os, re, json, sys, subprocess, time, statistics, tempfile, resource

t = Path.cwd()
core = Path(__file__).resolve().parents[1]
env = dict(
    os.environ, RATES=str(core / "data/corpus/rates-usd.json"), UNITCAST_WORKERS="1"
)
corpus = [
    {"text": json.loads(row)["query"]}
    for row in (core / "data/corpus/corpus.jsonl").read_text().splitlines()
    if row.strip()
]
queries = [{"text": "5 km in miles"}] + corpus * 2
raw = "".join(json.dumps(q, ensure_ascii=False) + "\n" for q in queries).encode()


def trial(program):
    with tempfile.TemporaryFile() as f, tempfile.TemporaryFile() as log:
        f.write(raw)
        f.seek(0)
        start = time.monotonic()
        p = subprocess.Popen(
            [program], env=env, stdin=f, stdout=subprocess.DEVNULL, stderr=log
        )
        _, status, usage = os.wait4(p.pid, 0)
        elapsed = time.monotonic() - start
        p.returncode = os.waitstatus_to_exitcode(status)
        log.seek(0)
        full = log.read().decode()
        if p.returncode:
            raise RuntimeError(full[-1000:])
        first = int(re.search(r"buttons: (\d+) us", full)[1])
        n, total = map(int, re.search(r"rows=(\d+) total_ns=(\d+)", full).groups())
        assert n == len(queries)
        return dict(
            first_us=first,
            mean_other_us=round((total / 1000 - first) / (n - 1), 3),
            peak_KiB=usage.ru_maxrss,
            wall_seconds=round(elapsed, 3),
            rows=n,
        )


for k in range(3):
    for name in ["latest-jvm", "latest"]:
        print(
            json.dumps({"program": name, "trial": k + 1, **trial(t / name)}), flush=True
        )
