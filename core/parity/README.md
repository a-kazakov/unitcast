# Independent arithmetic and replay

From `core/`, run `python3 parity/rate_chains.py` to check the printed
formulas and answers for 312 chains of rates. The checker uses rational
arithmetic, the bundled rates, a fixed clock and the host time zone database.
It checks that the operands survive, evaluates the printed grouping and
compares each alternative in the unit of that row. To check a particular
build, pass the path to its `unitcast-replay` executable.

For a larger comparison between two revisions, generate one request stream
in a scratch directory and run both builds against that file. For example,
start in `core/` and use Python 3.11 or newer.

```sh
core=$PWD
cargo build --release --locked -p unitcast-replay
mkdir -p ../../recording
cd ../../recording
python3 "$core/parity/generate.py" > queries.jsonl
RATES="$core/data/corpus/rates-usd.json" "$core/target/release/unitcast-replay" < queries.jsonl | gzip > answers.jsonl.gz
```

There is one answer for every request. The same row in `sections.txt`
names the input family. Compare the complete JSON objects, preserving array
order and ignoring object key order. Keep the same request file and rates
when comparing different builds.
