# unitcast

Project overview, commands and the module table are in [CLAUDE.md](CLAUDE.md). The rules are in
[docs/ENGINEERING.md](docs/ENGINEERING.md), the product is in [docs/SPEC.md](docs/SPEC.md).

## Code Review Rules

Check every change against `docs/SPEC.md` and `docs/ENGINEERING.md`. Report only problems that this
change adds or makes worse, each with the file, the line and an input or state that goes wrong.

### Verdict

- The first line of the review is exactly `CODEX-VERDICT: APPROVE` or `CODEX-VERDICT: CHANGES`, with
  nothing before it. Post the review on the current head commit.
- After posting the review, publish the status: `gh workflow run codex-review.yml --ref main -f pr=<number>`.
- Never edit or dismiss a verdict. To correct one, post a new review on the same commit and publish again:
  the last verdict counts. If it happened by accident, run the command above again: until then the old status
  stays.
- Any broken rule below means `CHANGES`. Style that detekt or lint already checks does not.

### Parser

- The core never branches on a concrete word, unit, dimension, language or currency. Use a new rule
  or catalog data.
- No unit, currency, dimension, symbol, alias or prefix appears in a parser module, including comments
  and tests. Use the invented test catalog. The architecture checks must derive the forbidden
  vocabulary from the catalog tables.
- Each context-dependent word is one module in `core/rules` with a documented contract and its own
  tests. A rule does not use another rule. The parser has no dependency on the rules crate.
- Rules see roles, dimensions and written numerators and denominators, never the identity of a unit.
- The parser never sees a conversion factor or an exchange rate.
- Every node keeps its source span. Errors carry a span and a typed reason, not a message string.
- Unknown words are errors. A number directly before `(` is an error.
- No clock, default locale, I/O or global state. The caller passes the moment and the locale.
- Text printed for the parsed line gives the same tree meaning when it is parsed again.

### Modules and architecture tests

- Dependencies follow the table in `CLAUDE.md`. Explain any new edge in Rust’s `module_policies` or
  Android’s `modulePolicies` in the pull request description.
- An architecture test is not weakened, skipped or given an exception to let a change pass. Each check
  keeps a deliberate violation that proves it can fail.
- Adding a language does not touch the parser or the evaluator.
- Every crate forbids unsafe code. Keep checked arithmetic and size, stack and search bounds.
  A query must return an answer or a typed error, even through the native boundary.
- Change the native API in `core/bindings` and regenerate the Kotlin files with
  `android/tools/generate-bindings.sh`. Screen tests use a fake calculator.

### Numbers, units and rates

- Factors are exact. No binary floating-point artefact reaches an answer.
- Temperature is affine. A moment is not a duration. Each dimension uses one unit within a displayed unit.
- Rates keep their date. The last cache works offline and the bundled snapshot works on first launch.

### App

- The input, the parsed line and the main answer stay fully visible with the keyboard open, in landscape,
  in split screen and at font scale 2.0. Alternatives are whole rows computed from the remaining height.
- Parsing runs off the main thread, and a stale result never replaces a newer one.
- Unfinished input shows no error while the user types.
- Interactive elements have a TalkBack label, and state is not shown by colour alone.
- An alpha or beta dependency has a reason in `docs/STANDARDS.md`.

### Repository and workflows

- Third-party actions are pinned by commit SHA. Workflow permissions are minimal.
- Pull request titles, bodies and branch names reach a shell only through environment variables.
- No key, password or token is committed. A release without signing secrets fails with a clear message.
- The change has one purpose and tests for its behaviour. A UI change has screenshots.

The checks guard against mistakes and races, not against a malicious insider: pull requests come from our own
agents and the owner. `codex-review` is published by automation from `main`, which never runs code of the pull
request, but `ci` runs the workflow of the pull request itself, and any workflow in a branch of this repository
can ask for a token that writes a status. Therefore a pull request that edits `.github/workflows` is reviewed
for exactly that: that `ci` still runs every check, and that nothing but `codex-review.yml` writes the
`codex-review` status.
