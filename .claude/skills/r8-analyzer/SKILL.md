---
name: r8-analyzer
description: Analyzes Android build files and R8 keep rules to identify redundancies,
  broad package-wide rules, and rules that subsume library consumer keep rules. Use
  this skill when developers want to optimize their Android app's size, remove redundant
  or overly broad keep rules, or troubleshoot ProGuard configurations. Don't use for
  general Gradle build errors, Compose UI performance, or runtime CPU profiling.
license: Complete terms in LICENSE.txt
metadata:
  author: Google LLC
  last-updated: '2026-12-18'
  keywords:
  - R8
  - proguard
  - keep rules
  - app size
  - optimization
  - shrinking
  - minification
  - obfuscation
---

## Step 1. Setup and configuration check

- Inspect `build.gradle`, `build.gradle.kts`, and `gradle.properties`.
- Use [references/configuration.md](references/configuration.md) to identify missing optimizations.
- **AGP** : If the version is lower than 9.3, suggest migration to 9.3. AGP 9.3 has the simplified [`optimization {}` DSL](references/android/topic/performance/app-optimization/enable-app-optimization.md) and the Configuration Analyzer task.
- **Full mode** : Verify `android.enableR8.fullMode=false` is removed from the `gradle.properties` file.

## Step 2. Analysis path selection

- Inspect `build.gradle`, `build.gradle.kts`, `settings.gradle`, `settings.gradle.kts`, `gradle.properties`, and `libs.versions.toml` to get the AGP and R8 versions. An R8 version pinned in `settings.gradle(.kts)` replaces the R8 bundled with AGP.
- Find the app module (usually `app`) and a build variant with R8 enabled (usually `release`). The following commands use them as `<module>` and `<Variant>`, for example `:app:minifyReleaseWithR8`.
- The helper scripts are in this skill's `scripts/` directory. In the following
  commands, `<skill_dir>` is this skill's directory. Run every command from the
  project root.

### Path A: Standalone Gradle task (AGP \>= 9.3.0)

- **Step 1: Check requirements** : Python and the `protobuf` package 6.33.4 or later are mandatory (used by [`scripts/keep_radius_pb2.py`](scripts/keep_radius_pb2.py)). Do not install packages: if the import fails, report rule-level findings without scores and say why.
- **Step 2: Run standalone task on R8-enabled build** : Use the module and variant you found during path selection. Run `./gradlew :<module>:analyze<Variant>R8Config` (for example, `./gradlew :app:analyzeReleaseR8Config`). It generates the report in `<module>/build/reports/r8/` (for example, `app/build/reports/r8/r8-config-analyzer-release.pb`). Wait for this command to finish before proceeding.
- **Step 3: Analyze** : Run the analysis script [`scripts/analyze.py`](scripts/analyze.py) as `python3 <skill_dir>/scripts/analyze.py`. Pass `<module>/build/reports/r8` (the report) and `tmp/keepradius/analysis_result.md` (the output) as its arguments. Wait for this command to finish.

## Step 3. Report generation

- **Format** : Follow [references/report-format.md](references/report-format.md) strictly.
- **Redundant rules** : Check keep rules against [references/inspect-rules.md](references/inspect-rules.md). If a keep rule matches a pattern in [references/inspect-rules.md](references/inspect-rules.md), include the pattern's guidance and remediation alongside the impact metrics.
- **Input** : Read `tmp/keepradius/analysis_result.md`. Take every number and source from it (Scores, Impacts, Kept packages, Kept classes, Source, Editable). Don't query the R8 report or `analyze.py` yourself.
- **Output** : Short progress updates are fine while Gradle runs; the final message is the report only. Output only the raw Markdown report in the chat. Do not output conversational filler (for example, "Here is your report..."). Do not provide recommendations, next steps, or any other text outside of the sections defined in [references/report-format.md](references/report-format.md). Do not mention the path used for analysis of the configuration.

## Constraints

- **Strict output limit**: The final output must strictly be the Markdown report and nothing else.
- **No code changes** : Research and suggest only; do not modify project files. Create files only under `tmp/` (analysis output, the settings backup, and any scratch scripts). Never write the report to a file.
- **No placeholder scores** : Never print `N/A%` as a score.
- **No redundancy**: Do not explain R8 benefits or reference skill internal files in the report.
- **Focus**: Omit sections (for example, Subsumed Rules, Configuration) if no issues or items are found.

<!-- Modified for unitcast on 2026-12-30, see .claude/skills/SOURCES.md. -->
