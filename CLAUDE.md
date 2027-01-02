# unitcast

One-line unit converter and calculator for Android, package `net.akazakov.unitcast`.

Read before you change anything:

- `docs/SPEC.md`: the product, the source of truth.
- `docs/ENGINEERING.md`: mandatory rules. They win over any skill or habit.
- `docs/STANDARDS.md`: adopted guidance and versions, and where we deviate from a skill.

## Commands

Start in the repository root. See [README.md](README.md) for Android prerequisites.
The Rust workspace uses stable Rust and the lockfile under `core/`.
The independent replay tests use Python 3.11 or newer with the system time zone database.

The machine is shared, and `ci` runs everything anyway. Use as few builds and tests as you can, and check only what
you really need to know: finish the change first, use a syntax check (`cargo check`, `compileDebugKotlin`) while you
work, and then run the tests of the parts that changed.

```bash
# Core, including the architecture and corpus tests
rustup component add clippy rustfmt
cargo install --locked cargo-deny  # once
(cd core && cargo test --locked --workspace --no-fail-fast)
(cd core && cargo fmt --all -- --check && cargo clippy --locked --workspace --all-targets -- -D warnings)
(cd core && cargo deny --locked check)
(cd core && UNITCAST_SEED=61 UNITCAST_FUZZ=100000 cargo test --locked -p unitcast --test all fuzz)

# Non-Android targets
rustup target add aarch64-apple-ios wasm32-unknown-unknown
(cd core && cargo check --locked -p unitcast-bindings --target aarch64-apple-ios)
(cd core && cargo build --locked -p unitcast --target wasm32-unknown-unknown)

# After changing the native API, regenerate and commit the Kotlin files
android/tools/generate-bindings.sh
(cd android && ./gradlew --continue detekt lint :app:assembleDebug)  # -Pabis=x86_64 builds the library for one ABI only
(cd android && ./gradlew :app:assembleRelease)
(cd android && ./gradlew :app:testDebugUnitTest :app:verifyRoborazziDebug)  # fake calculator
(cd android && ./gradlew :bindings:test :rates:test :architecture-tests:test)
(cd android && ./gradlew :app:connectedDebugAndroidTest)  # running emulator
(cd android && ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest) && android/tools/test-app.sh  # the same, faster, with times
(cd android && ./gradlew :device-tests:assembleDebugAndroidTest)
android/tools/test-release.sh <signed APK> <APK of the tests>  # every control; replaces an installed app
(cd android && ./gradlew :app:recordRoborazziDebug)  # inspect each changed image

# All test suites together on Linux, including workflow tests (Node.js and jq)
tools/test-all.sh
UNITCAST_DEVICE_TESTS=1 tools/test-all.sh  # include the connected device
tools/test-all.sh app  # what one machine of ci does: core, app or device
```

The screen suite reads prepared answers without loading Rust. `:bindings:test` checks all of them
against the host engine. Edit requests in `android/bindings/src/test/resources/screen-queries.jsonl`.
Run `(cd android && ./gradlew :bindings:test -PupdateSamples)` to regenerate `answers.json` after a
deliberate change, then inspect the diff and rerun the screen suite.

## Modules

The table lists allowed dependencies within the repository. Paths in the first column are relative
to `core/` for Rust and Gradle project names under `android/` for Kotlin.

| Module | Holds | May depend on |
|---|---|---|
| `number` | Fractions, complex numbers, functions, exact forms and decimal rounding | None |
| `history` | Stored entries, reading choices and decaying scores | None |
| `policy` | Typed numeric constants compiled from the parser and catalog tables | None |
| `parser` | Tokens, grammar, rule contracts, reading search, tree and parsed line | `number`, `policy` |
| `rules` | Independent modules for context-dependent words and their registry | `parser`, `number` |
| `catalog` | Units, exact scales, language tables, places and zone resolver | `parser`, `number`, `policy` |
| `evaluator` | Operations on quantities, dates and moments | `catalog`, `parser`, `number` |
| `converter` | Candidate units, ranking and combined answers | `catalog`, `parser`, `number` |
| `engine` (crate `unitcast`) | Public API, rate validation, readings, buttons, answers, copy texts and history projection | `number`, `history`, `parser`, `rules`, `catalog`, `evaluator`, `converter` |
| `bindings` | UniFFI records, callbacks and entry points | `engine` |
| `replay` | Host command for streams of JSON requests | `engine` |
| `architecture` | Source and dependency tests | `catalog` in tests |
| `:bindings` | Generated Kotlin API and host library tests | None |
| `:rates` | Downloads, dated cache and bundled snapshot | `:bindings` |
| `:app` | Compose UI, device context, settings and persistence | `:bindings`, `:rates` |
| `:device-tests` | Tests that use the installed release build like a person | None |
| `:architecture-tests` | Gradle dependency tests, and what may be implemented of Android and Compose | None |

`module_policies` in `core/architecture/tests/support/mod.rs` and `modulePolicies` in
`android/architecture-tests` enforce the table. Register and justify new dependencies.
Preserve the deliberate violations that prove each check works. Parser and rule tests use invented
units, even in comments and fixtures. The architecture tests derive the forbidden vocabulary from
the catalog tables. See [core/TESTS.md](core/TESTS.md) for the test map.

## Workflow

- Branch off current `main`, one purpose for each pull request, update by rebase. Never push to `main`.
- Merging is squash only. Do not merge without green `ci` and `codex-review`.
- `codex-review` is published by the workflow on `main` when the reviewer starts it after a review. A new
  commit has no status until then, so it cannot be merged.
- Never post a `CODEX-VERDICT` for your own change.
- To release, change `versionName` and raise `versionCode` in `android/version.properties`.
- Never commit a key. The repository is public.
- Skills live in `.claude/skills`; `.agents/skills` links to them. Record every change to them in
  `.claude/skills/SOURCES.md`.
