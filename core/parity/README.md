# Comparing complete responses

Use Python 3.11 or later, Java 21, Gradle's Android SDK, Rust, Git and Linux
with flock. Fetch the Kotlin revision first. Work in a new directory outside
the checkout for each revision or change of inputs.

```sh
git fetch origin main
parity="$PWD/core/parity/run"
mkdir ../recording
cd ../recording
"$parity" prepare origin/main
"$parity" record
"$parity" replay
"$parity" snapshot
"$parity" controls
"$parity" compare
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

The full recording for a64598b6 uses 748,757 queries including the narrower
rules for totals. The previous 3b7e4fb3 comparison had 4,033 open differences
in 747,259 queries. Outstanding groups include multilingual choices and
language evidence, mixed arithmetic in random formulas, date readings,
and unit selection in localized answers. See DIFFERENCES.md for the groups
already explained. Compare the entire latest main before release.
