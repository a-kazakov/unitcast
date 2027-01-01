# Comparing complete responses

Use Python 3.11 or later, Java 21, Gradle's Android SDK, Rust, Git and Linux
with flock. Fetch the Kotlin revision first. Work in a new directory outside
the checkout for each revision or change of inputs.

```sh
git fetch origin main refs/pull/5/head
parity="$PWD/core/parity/run"
mkdir ../recording
cd ../recording
"$parity" prepare a64598b6
mkdir inputs
git -C "$(dirname "$parity")/../.." archive 09851533 core/parity core/data/corpus docs android/app/src/main/res | tar -xC inputs
python3 inputs/core/parity/generate.py > queries.jsonl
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
reference. The input archive freezes the corpus, examples and language data
for this comparison. Omit the three lines after prepare to start a new
comparison from today's tables.

Snapshot saves every difference as a compressed row containing its one-based
index, request, Kotlin response and Rust response. Controls replay focused
requests such as explicit edits of a unit button. The comparison checks the
complete JSON objects, including the order of arrays. See equalities.json
and equivalent_buttons.py for equivalence conditions, OLD-BUGS.md for
corrections and accept.py for the order of checks. The report writes
results/summary.txt, results/verdicts.txt and results/open.diff. To inspect
a case, run `python3 "$(dirname "$parity")/pickrows.py" results 1234`.

## Coverage

The fixed Kotlin recording at a64598b6 covers 748,757 queries in 75 languages.
The generated input has SHA-256
`b853f67b4381457007517a66e585b0cc5b8fb9e30bfff915202ab0449e3624ad`.
A separate replay exercises 1,824 stored choices including reopened queries.
It saves all fields in picked.json.gz and lists differences in picks.diff.
Another 450 queries exercise signs, percentages and counts after prices and
speeds. The suffix check exits with an error for unexplained differences.

For grouped arithmetic, compare the standalone operand before checking the
number. For joined questions, compare the positions and meanings of the
individual words. If words change roles, the alternate reading must appear
in splices.tsv. The independent evaluator must reproduce the explicit
formula and the complete answer list. See DIFFERENCES.md and OLD-BUGS.md.
