# Adopted standards

[Engineering rules](ENGINEERING.md) take precedence. Android guidance was checked on 2026-12-30.
The shared engine and native library guidance was checked on 2027-01-01.

## Guidance

| Source | Page updated | Adopted |
|---|---|---|
| [Architecture recommendations](https://developer.android.com/topic/architecture/recommendations) | 2026-12-23 | One activity, Compose only, unidirectional data flow, state from a `ViewModel` as one `StateFlow`, collected with `collectAsStateWithLifecycle`, repositories over data sources, fakes instead of mocks. Manual dependency injection, which the page allows for simple apps |
| [Modularization](https://developer.android.com/topic/modularization) and [patterns](https://developer.android.com/topic/modularization/patterns) | 2026-12-17, 2026-12-23 | Rust for the shared engine, Kotlin/JVM for platform adapters, version catalog, convention plugins, `:app` as the mediator that wires implementations |
| [Window insets in Compose](https://developer.android.com/develop/ui/compose/system/insets-ui) | 2026-12-24 | `enableEdgeToEdge`, inset padding modifiers instead of reading inset values in composition, one `windowInsetsPadding(WindowInsets.safeDrawing)` at the root for the bars, the cutout and the keyboard, `adjustResize` |
| [Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3) | read 2026-12-30 | `MaterialExpressiveTheme`, colours and text styles only from the theme. No dynamic colour, which the page only offers: the app has its own light and dark schemes |
| [App quality](https://developer.android.com/quality) | read 2026-12-30 | The four pillars as a review checklist: core value, user experience, technical quality, privacy and security |
| [AGP 9.5](https://developer.android.com/build/releases/agp-9-5-0-release-notes) and [built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin) | 2026-12-28, 2026-12-14 | No `kotlin-android` plugin, `optimization { enable = true }` for R8 and resource shrinking |
| [Kotlin 2.5.0](https://kotlinlang.org/docs/whatsnew25.html) and [Gradle compatibility](https://kotlinlang.org/docs/gradle-configure-project.html) | read 2026-12-30 | Strict equality checks for structural classes in JVM modules |
| [Compose](https://developer.android.com/jetpack/androidx/releases/compose) and [Material 3](https://developer.android.com/jetpack/androidx/releases/compose-material3) releases | read 2026-12-30 | Stable BOM only. Expressive APIs are stable in Material 3 1.5.0 |
| [ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo) and [retrace](https://developer.android.com/topic/performance/app-optimization/troubleshoot-the-optimization) | 2026-12-17, 2026-12-01 | The reasons of Android for the end of a process, with the traces of native crashes from Android 12 on. The mapping file of every release is published |
| [ML Kit GenAI APIs](https://developers.google.com/ml-kit/genai), [Prompt API](https://developers.google.com/ml-kit/genai/prompt/android/get-started), [terms](https://developers.google.com/ml-kit/terms) and [data disclosure](https://developers.google.com/ml-kit/android-data-disclosure) | read 2027-01-02 | Ask `checkStatus` before every use, call the model only while the app is visible, and do not repeat a request after `BUSY` or a used up quota. The metrics of the library are not sent: the manifest removes their transport |
| Skills in `.claude/skills` | see [SOURCES.md](../.claude/skills/SOURCES.md) | All of them, with the deviations below |

## Shared engine

Use stable Rust, edition 2024. [Cargo.lock](../core/Cargo.lock) pins the complete graph.
[Cargo-deny](https://embarkstudios.github.io/cargo-deny/cli/index.html) checks advisories, sources and
licences against [the policy](../core/deny.toml). Update [NOTICE](../NOTICE) with dependencies.

| Dependency | Purpose |
|---|---|
| `num-bigint`, `num-integer`, `num-rational`, `num-traits` | Exact fractions, powers and decimal rounding |
| `unicode-normalization` | Match equivalent spellings and combining marks |
| Jiff 1.1.1 and [jiff-tzdb](https://docs.rs/jiff-tzdb/latest/jiff_tzdb/) 1.0.0 | Calendar calculations, device TZif records and the fallback IANA database |
| `serde_json`, `serde` | Preserve decimal literals in rate tables and stream test queries through the host command |
| [UniFFI](https://mozilla.github.io/uniffi-rs/latest/) 0.33.0 | One native API for Kotlin and Swift. The generator runs only on the host |
| `allocation-counter`, `regex`, `syn`, `proc-macro2` | Test allocation growth and check source boundaries with tokens and spans |

## Android versions

| Component | Version | Why |
|---|---|---|
| Android Gradle Plugin | 9.5.3 | Current stable; 9.6 is a release candidate |
| Gradle | 9.9.4 | Current stable. The documentation of Kotlin 2.5.0 lists Gradle up to 9.8.1 as fully supported; newer Gradle is allowed, and our build and tests pass |
| Kotlin and the Compose compiler | 2.5.0 | Current stable. Its documentation lists AGP up to 9.4.1 as fully supported; newer AGP is allowed, and our build and tests pass |
| JDK | 21 to run Gradle, 17 as bytecode target | 21 is needed by Robolectric for SDK 36; 17 is what AGP 9 uses |
| compileSdk, targetSdk, minSdk | 37.2, 37, 26 | Newest stable platform. 26 has `java.time` and adaptive icons without backports |
| Build tools | 36.0.0 | Default of AGP 9.5 |
| Compose BOM | 2026.12.00 | Current stable: Compose 1.13.1, Material 3 1.5.0 |
| Activity Compose, Core KTX | 1.13.1, 1.20.0 | Current stable |
| Lifecycle | 2.11.1 | Current stable |
| DataStore Preferences | 1.3.0 | Current stable. A list of 1,000 short lines and one of 50 do not need a database |
| WorkManager | 2.12.0 | Current stable. It starts [on demand](https://developer.android.com/develop/background-work/background-tasks/persistent/configuration/custom-configuration), not with the app |
| ML Kit GenAI Prompt API | 1.0.0 | Current stable. The only public way to Gemini Nano, the model of Android. It needs API 26, like the app |
| Navigation Event | 1.2.0 | Current stable |
| Coroutines | 1.11.0 | Current stable |
| JUnit | 6.1.3 in JVM modules, 4.13.2 in `:app` | Robolectric and the Compose test rule still use JUnit 4 |
| Robolectric, Roborazzi | 4.18.1, 1.84.0 | Current stable; UI and screenshot tests without a device |
| Android NDK | 29.0.14206865 | Link at API 26 for arm64-v8a, armeabi-v7a, x86_64 and x86 with [16 KB page support](https://developer.android.com/guide/practices/page-sizes) |
| JNA | 5.19.1 | Loads the generated UniFFI interface on Android and on the host JVM |
| AndroidX Test Runner | 1.7.0 | Exercises the packaged native library and the installed release build on an emulator |
| [UiAutomation](https://developer.android.com/reference/android/app/UiAutomation) | Android 8 and later | `:device-tests` reads all windows and sends touches with it. It is a part of Android, so the release build needs nothing for the tests |
| detekt | 2.0.0-alpha.8 | **Alpha.** The stable 1.23.8 predates Kotlin 2.5. This release is built against Kotlin 2.5.0 and AGP 9.5.3. It is a build tool and does not reach the APK |
| ktlint rules, Compose rules | 2.0.0, 0.7.0 | The versions made for this detekt release |

GitHub Actions are pinned by commit in the workflow files, with the version in a comment. Dependabot
proposes updates every week.

## Where we deviate from a skill

- `testing-setup` proposes Compose Preview Screenshot Testing. Its engine is an alpha and the AGP test
  suites are experimental, so we use Roborazzi, which is stable and runs on Robolectric, already needed
  for the behaviour tests.
- `testing-setup` and the architecture page propose Hilt. One screen does not need it.
- `testing-setup` proposes UI Automator or the Compose rule for tests of the whole app. `:device-tests` finds the controls by itself, needs the layers of the windows for that, and must not be linked to the app.
- `testing-setup` proposes JaCoCo. Coverage can be added when there is logic to measure.
- `adaptive` requires Navigation 3. The app has one screen and few pages on top of it, so one enum and
  Navigation Event for the back gesture are enough, and the panes of a large window are places in one custom layout.
- `edge-to-edge` prefers `Scaffold` or `fitInside` for the keyboard. The screen has no app bar, and one padding
  modifier at the root, which the insets page also describes, gives the same result and cannot pad twice.
- `m3-expressive-compose` proposes dynamic colour. The app keeps the colours of its icon on every phone.
- `m3-expressive-compose` was written for Material 3 1.5.0-beta02. We use 1.5.0; when they disagree, the
  release notes win.
- `agp-9-upgrade` is for migrations. The project starts on AGP 9.5, so it is only a reference for the DSL.
- `kotlin-api-design` and others cover Kotlin Multiplatform, which this project does not use.

## Later

The app uses the profiles that the Compose libraries bring. Custom baseline profiles and
Macrobenchmark are separate from the emulator test of the packaged library.
