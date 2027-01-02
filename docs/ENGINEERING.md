# Engineering rules

[The specification](SPEC.md) defines product behaviour. The following implementation rules are mandatory.
[The module table](../CLAUDE.md) lists allowed dependencies and commands.

## 1. Shared engine

The Cargo workspace is in `core/`. Construct `unitcast::Engine` once for the active languages and
the display language. Share it across threads and rebuild it when either changes. For each query,
call `Engine::answer(text, &request)`. The request supplies the instant, zone rules, region, locale
patterns, rates, local units, reading choices, scores and answer count. The response contains the
parsed line, menus, ordered answers with exact forms and copy texts, unit buttons and any error.
`Response::record` projects a successful query and optional copied answer into history and scores.
The platform decides when to save it. The engine never consults a clock, default locale, file,
network or process-wide state.

Edit the costs of competing readings in `core/parser/data/weights.txt` and conversion and currency
thresholds in `core/catalog/data/policy.txt`. The `policy` crate validates the tables and compiles
them into typed constants at build time. Each row gives a name and a number, with an optional type.

The parser decides what was written. The evaluator applies unit scales, rates and calendar rules.
The converter chooses units for the result. The engine assembles the answer and checks that the
displayed names can be typed back. The host command `replay` reads JSON lines and a fixed rate feed.

`core/bindings` describes the native interface once for UniFFI. Generate Kotlin from it and keep the
same interface for Swift. The Rust engine also builds for WebAssembly without the native bindings.
In `android/`, `EngineCalculator` adapts the generated API to `Calculator`. Screen tests supply
prepared answers through that interface. JVM integration tests load the host library and a device
test loads the one packaged in the APK.

### A local model

A platform may have a language model on the device. It is not part of the core. `Engine::formula_words` gives its
instruction the spellings that the engine reads for this user: units with their names in the active languages, months,
`today` and `now`. Everything else in a formula is the same in all languages: signs, `→`, Latin symbols, ISO codes and
dates. `Engine::foreign_numbers` names the numbers, dates and times of a formula that its phrase does not have. It has no
word list of its own: the engine reads the phrase and the formula, and the same code collects what each of them states:
numbers with their sign and scale, even in a unit like `per 100 g`, dates, times and the offsets of zones. The longest
text of the phrase that can be read decides what a word in it means. What a phrase leaves open, like the half of the day, is
not stated. These two checks, the numbers and an answer of the engine, are the only ones. Do not add a case for a phrase
or a retry.

On Android, `LocalModel` is the interface of the model and `GeminiNano` the implementation with the ML Kit GenAI Prompt
API. `ModelInterpreter` asks it once, and `res/raw/instruction.txt` is its instruction. The examples in it use many
languages, and none of them is a phrase of the test set. `core/engine/tests/fixtures/phrases.txt` has 100 phrases in 15
languages with the recorded formulas of a model, so everything around the model is tested without a phone. Every failure
of the library ends in a `Refusal`, and the app continues with the usual message. The reason is in the log without the
phrase. A long press on the line of the model in the settings shows the latest phrases with their formulas and reasons,
which are only in the memory. The model is downloaded only when the user asks for it in the settings. `ModelQuestion`
keeps one question for each Enter apart from the calculation, which starts over when the screen turns or new rates
arrive. `ModelQueryTest` checks this on a device with a model that waits for the test.

The library would send reports about its use to Google. The manifest removes the parts that do so, and `ManifestTest`
fails if a library brings them back or adds a permission. Without them the library logs that it has no backend, and drops
each report.

An error of the library does not mean that the phone has no model. `Status.Unavailable` is only for what the library says
about the phone. Every error is `Status.Failed`, and the settings, the log and the page of the reasons name its class or its
code.

Android and the libraries make objects of classes that only the manifest names, and R8 does not see that. Each
`assembleRelease` runs `checkReleaseManifestClasses`: every component and every class in the meta-data must be in the APK,
public, with a public constructor without parameters. If it fails, add a rule to `proguard-rules.pro` for the kind of the
class and not for the one class.

### Safety and limits

- Every crate declares `#![forbid(unsafe_code)]`. Only generated binding code may handle raw pointers.
  Keep the workspace Clippy denials for unchecked indexing, arithmetic, panics and placeholders.
  Return typed errors. The engine and the native query boundary catch unexpected unwinding and
  return `Internal`.
- Reject more than 20,000 UTF-16 code units or 1,000 split tokens, and reject 32 levels of parentheses.
  Bound recursive descent, numeric sizes and the depth and size of arithmetic traces independently.
  The growth tests exercise long queries and a 512 KiB stack. The public API fuzz test mutates
  corpus rows in parallel and checks the returned spans, menus and errors.

## 2. Parser

- The parser has no dependency on the catalog, rules, evaluator or platforms. It receives spellings,
  dimensions, written numerators and denominators, priorities and grammatical marks. Conversion
  factors and exchange rates stay outside the parser.
- No code branches on a particular unit, currency, dimension, language or word. Language-specific grammar and
  vocabulary belong in the corresponding data and rules. Shared constructions use the same rows. No real unit name, symbol, alias, prefix or currency appears in
  parser or rule code, tests, fixtures or comments.
- Each context-dependent word has an independent module in `core/rules`, a documented contract and
  its own tests. The engine registers the rules. They bind roles to productions and act on `Facts`
  about positions, dimensions and written operands. They cannot inspect unit identities or use
  one another.
- A token can have several readings, including places with a shared name and words whose role
  depends on the language. Try preferred readings first. Reject inconsistent dimensions and
  forbidden operations, such as multiples of a unit with an arbitrary zero. Keep viable readings
  available in menus and report the highest-priority failure if none works. Other meanings of a
  target become answers in order.
- `Analysis` shares tokens, phrases and alternatives across changes of reading. Search groups
  equivalent choices while retaining distinct menu entries and limits attempts according to the
  number of terms. The platform owns the three-second deadline and signals the shared
  cancellation flag. Poll it during parsing, evaluation, menus and button edits. A timeout
  discards the whole result and reports `TooComplex`. A newer edit supersedes the old query
  silently. Never build the whole product of ambiguous readings in memory.
- Every node keeps its source span. A failure carries a typed reason and a span. Positions in
  input and output are UTF-16 offsets. Unknown words are errors. A number before `(` is an error
  (`6/2(1+2)`, `2(3+4)`). A number before a constant or function multiplies (`2pi`, `2sqrt(3)`).
- The parsed line prints numbers, units, dates, clocks, functions, parentheses and operations.
  A zone acts on a moment. Print that operation in the language of the interface.
  The arrow introduces the form of an answer, including a date or a time of day.
  A slash comes before a unit. Retyping it must preserve its meaning. Show every assumption that
  affects the calculation, including an implied angle unit or duration of a month or year.
  Calendar months stay calendar months. Offer choices for open assumptions in the same menus.

### Contracts of the trickiest words
`per`: right side is a number with a unit that cancels a denominator on the left -> multiply; number with or without a unit and nothing to cancel -> divide; bare unit -> part of the unit (divide); bare units of one dimension on both sides and no numbers -> conversion factor (`feet per mile` = 5280).
`at` with a rate on the right: left matches the rate's denominator -> multiply; its numerator -> divide; both -> the side that is written in the same unit as the left side, the denominator first, and an error if there is none; neither -> the same for one factor of the left side, or else an error. The parser compares the units and passes the matching sides to the rule. A plain number on the left multiplies a measured amount. A single named factor can supply an amount for each unit on the left. Between a day and a time of day it joins them into one moment.
`in`, `over` and `for` before a number with a unit: one side cancels a written or implied denominator of the other -> multiply; otherwise -> divide. `in` before a bare unit is a conversion. If the unit only fits what the value has in the numerator, it keeps the units below it.
A query is an expression with at most one target after it. The tree keeps the two apart (`Tree`), and no expression contains a target. The evaluator gets the expression only; the converter gets the value and the target. An architecture test protects this, and a property test compares the value with and without targets.
A target at the end of the query needs no word if the value converts to it; any other bare unit after a value is an error. A word for a conversion that also names a unit is such a target if nothing follows it and no other word has to change its meaning for that. If it appears twice, both readings of the first one compete and the whole query decides: it is the unit if the number before it still needs one, `12 in in in`, and it converts a complete amount, `10 ft / 2 in in`, `100 cm^2 in in^2`. A bare unit at the beginning, before a conversion, is one of it, or the target if `in` and an amount follow.
A target may be several units (`Target::Units`), in the order of the query. The parser compares their dimensions and standards; the converter sorts them by size and divides the amount. It also rounds the last number, the only one that the interface does not round, because this can change the numbers before it. The answers of a query without a target use the same code with the sets of units in `units.txt`; no code knows which units belong together.

### Architecture tests

The parser tests use an invented catalog. The Rust architecture suite checks the Cargo graph,
rule isolation, environmental dependencies and vocabulary derived from the actual tables. It
checks Kotlin production literals too. The Android architecture suite checks Gradle dependencies.
Keep a deliberate violation for every check. Integration tests substitute units of unrelated
kinds in the same phrases. See [the test map](../core/TESTS.md).

All dimensions, units and languages are treated alike. `guard.rs`, `marks.rs` and the Android
architecture suite compare them, and each difference needs a line with its reason in
[the list](../core/data/test/differences.txt). A reason is a property of the thing. Do not add a
line to make a change pass: first look for a rule without the exception.

## 3. Units, rates and language

- Edit the text tables under `core/data` and `core/catalog/data`. The catalog build indexes the
  language folders and stores shared place names once. At runtime it prepares the selected
  languages. Adding a language must require no parser, evaluator, converter or engine code.
- Use exact factors. Temperatures are affine, moments and durations are distinct, and a reciprocal
  can express fuel use. Each dimension in a displayed unit uses a single unit.
- `Scalar` represents fractions, complex pairs of fractions and infinities. Operations requiring
  a real number check `real()`. Parse decimal rates without a binary floating-point intermediate.
  Round the screen and copy texts from the values.
- The caller can supply newer zone rules. Android reads the newest available system tzdata archive
  if its version exceeds the bundled one and supplies TZif records through `ZoneData`. Jiff reads
  those records. Missing or malformed records fall back to `jiff-tzdb`. To refresh the snapshot,
  run `cargo update -p jiff-tzdb` in `core/`, test the workspace and commit `Cargo.lock`.
- The last whole second Jiff can represent is `9999-12-30T22:00:00Z`. Conversions to or from a
  later instant return `out_of_domain`, even when the written local date still has four digits.
- `:rates` downloads the [daily feed](https://github.com/fawazahmed0/exchange-api) from
  `latest.currency-api.pages.dev`, with jsDelivr as a fallback. The core validates the table
  and keeps its date. Use the last good cache offline and the bundled snapshot on first launch.
  One `RatesStore` serialises writes. Check for updates on becoming visible and every few hours
  through `RatesWorker`, scheduled after engine startup. A manual refresh reports the outcome.

## 4. App and UX
- Current official guidance only: read it before writing code (section 6), and record what was adopted in `docs/STANDARDS.md` with links and dates. Prefer stable releases; justify every alpha or beta.
- Material 3 Expressive, dark theme, edge-to-edge, predictive back, adaptive layouts, TalkBack, large fonts.
- The app has a look of its own: the colours of the icon in one fixed light and one fixed dark scheme (`Colors.kt`), never those of the wallpaper. Every colour is a role of the scheme, even in menus and snackbars. Only a toast has the colours of the system. A test checks the contrast of the texts.
- Queries, answers, unit buttons and titles are in the poster font (`PosterType.kt`), running text in the font of the system. A word with a letter that the poster font does not have is entirely in the system font, and smaller: no word is in two fonts. A word ends where the script changes, so the units in `5 lbをkgに` look like all others in Latin letters. If the poster font has the script but not the letter, all words of the text are. Every text in a poster style goes through `inPosterFont`. The form of some letters depends on the language. In this font these are the Cyrillic ones, with one set for Bulgarian and another one under a language tag for all others. So the styles themselves have a list of locales (`posterLocales`), which also reaches the field: the first language of the user that is written in Cyrillic decides, and every one but Bulgarian gets the tag of the usual letters.
- The answers are a table (`answerTable`), and the main one is its first row: in the same columns and colours, only a little larger. So the table is measured before the rows are drawn, and `Answers` gets the space of all of them. Where the other answers are in a second column of the screen, they are a table of their own. The column of the numbers is as wide as the widest one of them. If an amount does not fit into its line that way, all amounts of the table get the same smaller size (`commonSize`). The rows that are in the way leave the column only if that makes the size larger by the factor `CONSIDERABLY_LARGER`; there is no other limit and no rule for a kind of unit. Anything not an amount starts at the edge. The space between two parts of an amount (`5 ft 9.29 in`) is wider than the one between a number and its unit. Whether an answer is rounded is in `ShownAnswer.roundedAt`, with the position of the ≈ sign. `Scalar::rounded` compares the value with the displayed number and rechecks close cases at 120 digits. `ShownAnswer.numbers` says what is a number; the app never reads the text again to find out, and never asks for a unit.
- The app opens with the cursor in the field and the keyboard up. On a page without a field the window closes the keyboard instead (`KeyboardWithWindow`): before Android 9 it would otherwise cover the page whenever the window regains the focus. A result needs no button.
- Rotating the device or resizing the window does not create the activity again (`configChanges`): the keyboard would close with the old one, on a slow device even permanently.
- **The keyboard never breaks the layout.** Lay out inside the area above the IME. The input, the parsed line and the main answer are always fully visible; the row of units comes next, as wide as the window and below all columns, and the number of alternative conversions is computed from the height that remains, whole rows only. Cover it with UI tests: small phone, landscape, split screen, font scale 2.0, keyboard open and closed.
- An empty field shows a title, a line and example queries in the space of the answers, whole rows of chips only, and moves nothing. `Examples` measures the texts first and then takes the longest beginning of the draw that fits. `ScreenLayout` computes the heights for the higher one of the two states between which the keyboard moves (`imeAnimationSource` and `imeAnimationTarget`), so they change once and not in every frame. The chip has no touch target of its own around it: its cell in the row, which includes half of the gaps, is the target. The queries are in `res/raw`: `shared_examples.txt`, which describes the format, for all languages, and one `examples.txt` for each language. `ExamplePool` draws twenty, one round of all groups after the other, each round in an order of its own. All of it comes from one random number, which is in the `SavedStateHandle` of `UnitcastViewModel`, so nothing else has to be stored. It exchanges long ones for shorter ones until all of them fit on a phone by an estimate of the width of the texts that are shown; two may have any length. It compares examples without their numbers and spaces, so each group of each language needs at least three that differ in more. `ExampleFiles` reads the files of the first query language off the main thread as soon as the languages are known. The engine then writes the shared lines with the symbols of this language (`Engine::in_own_symbols`): it reads the line and replaces each unit at its place in the text by what its button says, in the spelling that people type (`m2` for `m²`). Each unit is tried separately, first with its symbol and then with its name, and keeps the new word only if the line still means the same. The unit stays as written if its symbol cannot be typed and the name is only longer (`deg`). A compound can have a symbol without one for its parts (`mph`), and that holds in every language. So the app has no list of symbols, and the examples wait for the engine, like the buttons. In the shared lines `{currency}` is the currency of the country of the user, and a line with it is only for a user whose country has one. A test in `:rates` makes sure that the bundled rates have all of them, because the draw must not wait until the rates are read. The test `android.rs` of the engine calculates every line: a shared one must have the same answer in every language as in English, with the international symbols and with those of the language, and one in words the same answer next to English and with the numbers of another country, those with times on several days. The order of the languages rotates, because the test runs at every change. Only a human reader can tell whether a line in words means what it says, so read the parsed line of a new one. The app calculates an example when it is tapped. A tapped example is not a query of the user (no count, no history) until its text changes or an answer is copied.
- The exact line under a main answer that is rounded, or longer than its fraction, shares its height. `Scalar::exact_form` uses the arithmetic trace to build a bounded sum of fractions times roots and powers of π and e. The evaluator alone determines dimensions, scales and offsets. Omit an exact form that is too large or only restates the input. Tests compare exact forms with the digits offered for copying.
- One tap copies the first of `ShownAnswer.copies`. A long press shows all available ways, including more digits. The icon belongs to the same button. A tap uses the texts already in the answer. When the menu opens, call `Answer::precise` only on the selected row. That row caches the result. `CopyMenu` holds every number of the answer together with its calculation, and a single `Layout` inserts the numbers into the text for the screen, the plain copy and the copies with more digits. For inexact operations the core verifies the digits at 640 and 1280 digits of precision and checks for jumps. Omit uncertain digits. Round a ten-place copy from the longer copy. Keep calculations off the main thread and discard stale results.
- Errors appear on Enter only, even for unfinished input, and stay until the text changes. Without Enter keep the last useful state, and dim it at once, without an animation, while the text has no answer.
- A word with several readings is a control inside the text of the formula (`ReadingsControl`): inline content, so the line breaks and the direction stay those of one text. All its sizes are in em, so it shrinks with the formula, and it is as wide as its name, which is never cut. Words with one reading are plain text. A formula that is out of date keeps its controls, disabled, so typing moves nothing.
- Menus must not take the focus: that would close the keyboard (`OpenMenu`). The only exception is a menu that is opened with the keys of a physical keyboard. Before Android 13, the keyboard gets the back key first, so the screen closes an open menu before that (`MenuGuard`). So the touch that closes a menu also reaches what is below it, and a button there ignores it (`MenuState`). Nothing may reconnect the keyboard to the field while the user types: a character would be lost. The keyboard stays up when the device is rotated.
- Text that shrinks is laid out at the size that it gets, and all of it fits. No line ends inside a date or a time; a copy has ordinary spaces.
- The interface is translated into every language in `core/data/language` and in `locales_config.xml`, so the user can choose the app language in the Android settings. The `language` string of each file is the code of the language that the parsed line and the answers have. In right-to-left text, formulas and signed numbers stay readable: `ShownText` adds direction marks to what the screen shows, never to what is copied. A name of several words keeps its own direction as a whole. The query field shows exactly what was typed, without marks, because Compose copies what a field shows. Its first letter gives the direction, so a number at the beginning stays with its unit, and the system orders the rest. The menu of the text needs the clipboard of the system. A unit name that stands alone, as on a button, goes through `directedAs`: otherwise °C becomes C°.
- None of our classes replaces an object of Android or Compose, such as the clipboard, the toolbar of the text, the focus, the window or the input: they rely on more than their interface shows. Change our own data instead. `SourcesTest` in `:architecture-tests` reports such a class, and each such object that we provide in place of the one in Compose.
- The user waits for the engine at every start. What it does for every unit of the catalog must be cheap.
- The pages on top of the main screen are the values of `Page`; each has a parent, and one transition follows the back gesture of all of them.
- At the first launch the language of the interface and then those of the enabled keyboards become the list of the user (`Languages.setUp`), and it is stored at once. After that only the settings change it, and nobody asks for the keyboards again. Asking the `InputMethodManager` needs no permission, only the `queries` element of the manifest: without it Android shows only the current keyboard and those of the system. Another list needs another engine, which is built in the background, and a calculation waits for the one that belongs to the list. Anything that is a query or helps write one follows the first language of the list, and never the language of the interface: the examples of the empty field (`ExampleFiles`) and the unit buttons (`Engine::typed`). So the bundle must not be split by language. Texts, the parsed line and the answers follow the interface.
- **One score decides every preference.** The [ranking model](RANKING.md) uses (start + uses) × hints. The start comes from table order. History supplies recent uses, and each hint is a factor. Use this score for words, languages, places, angle units, answers and buttons. Keep separate usage lists for languages and for all other choices. `Request.local` supplies local units for this query only and puts them first among equivalent candidates. Preferences must never turn an answer into an error. If a name would mean something else when retyped with these preferences, choose another spelling. Each button types its label and, after an amount, must convert exactly that amount.

## 5. Repository, CI, releases
- Changes reach `main` only through a pull request, only by **squash and merge**. Merge commits are forbidden. Branch off current `main`; update a branch by rebase.
- Small pull requests with one purpose; the description says what changed and how it was tested, with screenshots for UI.
- From the push of a pull request to the result of `ci` takes at most five minutes. `.github/ci/plan.mjs` decides from the changed files what has to be checked, and it is the only place that does. Three machines then work at the same time: `core` has everything that Cargo checks and tests, `app` the Android analysis and the tests of the screens and of the architecture, and `device` the library, the prepared answers and the emulator. Another job is only worth it if one of them gets too long, because each machine needs a minute to get ready.
- The job `ci` is the required check. It is red if a job failed, was cancelled, or was left out although the plan asked for it (`.github/ci/gate.mjs`). A path without a rule in the plan needs everything.
- After a merge, `main` mostly has exactly the files that were tested as the merge result of the pull request. Then nothing runs again, except what has to store a cache.
- All tests together have a hard limit of 180 + 1800 / logical cores seconds, and each part in ci has one of 180 + 1200 / logical cores. Above half the limit it warns, and CI publishes the status `test-time`, which is always green. For a part, that is when `ci` begins to take longer than five minutes.
- A pull request builds the library for the emulator only, with the profile `quick` of Cargo, and makes no release build. Without a cache for its key, a run takes the last one; `main` starts a new one when that has grown too large. The dependencies are checked for known faults when they change and every day (`advisories`).
- There is one set of tests and no longer variant of it: a sweep over all languages covers every value and every pair that can interact, rather than every combination.
- The workflow `device` builds the signed release APK and takes one path through the whole app with it, the same on Android 8 and on Android 17 (`ScenarioTest`): a long press and a tap on every control, and a few formulas, which must get an answer. It fails on a crash, on an app that does not respond and on any error that the code in the APK writes to the log. It runs before a version is published, and by hand for a branch that changes what it checks. A release waits for it, so the scenario has a limit of two minutes without the launch of the app. Leave out what does not fit, and do not raise the limit. A new control gets a step there.
- A change that touches the input, the clipboard, a menu, the focus, a window or the life cycle runs this workflow on its branch before the merge. Tests on the JVM do not count for that.
- The correction of a bug starts with a test that fails on the old version.
- After corrections from a review, all checks from before the first review run again, including those on a device.
- Require green `ci` and `codex-review` on the current head before merging.
- A new version starts the build automatically: when `android/version.properties` changes on `main`, the release workflow builds the signed release APK, and the bundle (AAB) for the stores, runs the device tests on this APK, and only if all of them are green, tags the commit and publishes the same files in a GitHub Release. Neither is built by hand.
- Signing uses repository secrets `SIGNING_KEYSTORE_BASE64` and `SIGNING_KEYSTORE_PASSWORD` (PKCS12, alias `unitcast`). A release without them fails clearly. Never commit a key. The repository is public.
- Debug builds use the suffix `.debug`, so they install next to the release.
- Third-party actions are pinned by commit SHA, workflow permissions are minimal, dependency updates are automated.

### Reading a crash report

The settings offer a report after a crash (`CrashReports`). R8 shortens the names in the traces of a release, and the libraries in
the APK have no names of functions, so every release has both as files. Take those of the version in the line `App` of the
report:

```bash
gh release download v0.1.60 --pattern '*mapping*' --pattern '*symbols*' && gunzip unitcast-v0.1.60-mapping.txt.gz
"$ANDROID_HOME/cmdline-tools/latest/bin/retrace" unitcast-v0.1.60-mapping.txt report.txt

# A native crash: the folder is the one for the first ABI in the line "Device"
mkdir symbols && tar -xzf unitcast-v0.1.60-native-symbols.tar.gz -C symbols
"$ANDROID_HOME/ndk/29.0.14206865/ndk-stack" -sym symbols/aarch64-linux-android -dump report.txt
```

Releases before 0.1.60 have no such files.

## 6. Required reading before the first line of code
Read fully, then follow: https://developer.android.com/topic/architecture/recommendations , https://developer.android.com/topic/modularization , https://developer.android.com/develop/ui/compose/system/insets-ui , https://developer.android.com/develop/ui/compose/designsystems/material3 , https://developer.android.com/quality , the current AGP, Kotlin and Compose release notes, and every skill in `.claude/skills`.
