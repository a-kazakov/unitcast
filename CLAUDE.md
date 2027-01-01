# unitcast

One-line unit converter and calculator for Android, package `net.akazakov.unitcast`.

Read before you change anything:

- `docs/SPEC.md`: the product, the source of truth.
- `docs/ENGINEERING.md`: mandatory rules. They win over any skill or habit.
- `docs/STANDARDS.md`: adopted guidance and versions, and where we deviate from a skill.

## Commands

```bash
export ANDROID_HOME=$HOME/android-sdk

# Everything the ci job runs
node tools/tests/run.mjs               # the way to run the tests: all of them, within the time limit
./gradlew --continue detekt lint :app:assembleDebug :app:assembleRelease

./gradlew detekt --auto-correct        # format
./gradlew :architecture-tests:test     # module and parser boundaries
./gradlew -q :cli:run --args="'8 oz in liters'"  # try a query; options --at, --zone, --count, --refresh
node --test .github/tests/codex-review.test.mjs tools/tests/run.test.mjs   # the workflow (needs jq) and the script
./gradlew :app:recordRoborazziDebug    # rewrite the reference screenshots, then look at each one
```

All tests together have 3 minutes + 30 minutes / cores. At this limit the script stops them and fails. If they pass but
take more than half of it, its last line is a warning, and in CI the status `test-time` says so too: report this warning.

There is no emulator here: UI tests run on the JVM with Robolectric.

## Modules

| Module | Holds | May depend on |
|---|---|---|
| `:parser:core` | tokenizer, grammar, reading search, tree, contracts | nothing |
| `:parser:rules` | one package for each context-dependent word, and their list | `:parser:core` |
| `:units` | units, currencies, dimensions, exact factors | `:parser:core` |
| `:language` | the words, forms, number and date patterns of all languages, one folder of data for each | `:parser:core`, `:units` |
| `:evaluator` | operation tree to value, unit, source, target | `:parser:core`, `:units` |
| `:converter` | which units to show the value in | `:evaluator`, `:parser:core`, `:units` |
| `:rates` | daily exchange rates, cache, bundled snapshot | `:units` |
| `:engine` | the one entry point: text in, parsed line and answers out; wires parser, evaluator and converter | all above but `:rates` |
| `:app` | UI; gives the engine the clock, the zone and the rates | all of them but `:cli` and `:corpus` |
| `:cli` | tries a query on the command line, not shipped | `:engine`, `:language`, `:parser:core`, `:rates`, `:units` |
| `:corpus` | tests only: real queries with their expected meaning, value and answers | all of them but `:app` and `:cli` |

`:architecture-tests` enforces the table; the policy is `modulePolicies` in `ModuleGraph.kt`. A new
module or edge needs an entry there. Do not weaken an architecture test to make a change pass.

Comments, names and tests in the parser modules use invented units, because a real unit name fails the build.
The forbidden words come from the data: each data module (`:units`, `:language`) implements `Vocabulary` of
`:parser:core`, derived from its own tables, and the architecture tests find it by type. A data module with
content but no vocabulary fails the build.

## Workflow

- Branch off current `main`, one purpose for each pull request, update by rebase. Never push to `main`.
- Merging is squash only. Do not merge without green `ci` and `codex-review`.
- `codex-review` is published by the workflow on `main` when the reviewer starts it after a review. A new
  commit has no status until then, so it cannot be merged.
- Never post a `CODEX-VERDICT` for your own change.
- To release, change `versionName` and raise `versionCode` in `version.properties`.
- Never commit a key. The repository is public.
- Skills live in `.claude/skills`; `.agents/skills` links to them. Record every change to them in
  `.claude/skills/SOURCES.md`.
