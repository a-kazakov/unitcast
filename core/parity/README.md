# Comparing complete responses

Use Python 3.11 or later, Java 21, Gradle's Android SDK, Rust, Git and Linux
with flock. Fetch the Kotlin revision first. Work in a new directory outside
the checkout for each revision or change of inputs.

```sh
git fetch origin main google
parity="$PWD/core/parity/run"
mkdir ../recording
cd ../recording
"$parity" prepare a64598b6
"$parity" record
"$parity" replay
"$parity" snapshot
"$parity" controls
"$parity" compare
"$parity" suffixes
python3 "$(dirname "$parity")/picks.py"
"$parity" benchmark
```

The reference is a Git archive. The CLI adds the app's history and scoring
functions. Both programs read the same requests and rate snapshot. Recording
can resume after the last complete batch. To retry a changed Rust build,
move results aside, then repeat from replay. Keep the same queries and
reference. Rebuild the recordings if the corpus, examples or settings change.

Snapshot saves every difference as a compressed row containing its one-based
index, request, Kotlin response and Rust response. Controls replay focused
requests such as explicit edits of a unit button. The comparison checks the
complete JSON objects, including the order of arrays. See equalities.json
and equivalent_buttons.py for equivalence conditions, OLD-BUGS.md for
corrections and accept.py for the order of checks. The report writes
results/summary.txt, results/verdicts.txt and results/open.diff. To inspect
a case, run `python3 "$(dirname "$parity")/pickrows.py" results 1234`.

## Outstanding groups

The fixed Kotlin recording at a64598b6 covers 748,757 queries in 75 languages.
A separate replay exercises 1,824 stored choices including reopened queries.
The comparison at c32d1c3c had eleven open cases involving choices on rates,
symbol powers and a repeated mixed target. Repeat the complete comparison
after changes to these rules. See DIFFERENCES.md for the groups already
explained. The picks replay records all fields in picked.json.gz and lists
all differing fields in picks.diff without applying any equivalence rules.
