# Vendored agent skills

Third-party text, copied on 2026-12-30 from the commits below. `.agents/skills` holds one symbolic link
for each skill, so Codex reads the same files. Do not update a skill without reading the difference.

| Skills | Source | Commit | Licence |
|---|---|---|---|
| `adaptive`, `agp-9-upgrade`, `android-cli`, `edge-to-edge`, `jetpack-compose-performance`, `navigation-event`, `r8-analyzer`, `testing-setup` | https://github.com/android/skills | `c3391a1fd07434c7d4e4b34838cbca26e5f569d0` | Apache-2.0, `LICENSE.txt` in each skill |
| `compose-animations`, `compose-component-design`, `compose-focus-navigation`, `compose-performance`, `compose-state-and-effects`, `compose-ui-testing-patterns`, `kotlin-api-design`, `kotlin-concurrency-and-flow`, `kotlin-control-flow`, `simplify-changes` | https://github.com/chrisbanes/skills | `27c399d39d0db756895c7bef974dc0af70d382aa` | Apache-2.0, `LICENSE` in each skill |
| `m3-expressive-compose` | https://github.com/sanikantv/m3-expressive-skill | `816a53d2e4ee9e4b5d6d2b075e9fd1785277f982` | MIT, `LICENSE` and `NOTICE.md` in the skill |

## What we changed

We removed instructions that make network calls, use credentials, install software or go beyond writing
good code. Every other file is an exact copy.

| File | Change |
|---|---|
| `android-cli/SKILL.md` | Removed the `curl \| bash` installation, SDK installation, documentation search, skill installation and self-update, and the help for `auth`, `docs`, `init`, `sdk`, `signals` (Crashlytics), `skills`, `update`, `device remote` and `studio version-lookup`. Shortened the description to match |
| `r8-analyzer/SKILL.md` | Removed `pip install`, and path B, which downloads another R8 version and edits `settings.gradle`. Without `protobuf` the skill reports without scores. The two scripts are unchanged; they only read the local report and write the result |
| `r8-analyzer/references/full-build-config-analyzer.md` | Deleted, it only served path B |
| `testing-setup/SKILL.md` | Removed the last step, which rewrites `AGENTS.md`, and a link to a raw file on GitHub |
| `agp-9-upgrade/references/recipes.md` | Removed the advice to check out another repository |
| `android skills add ...` hints in five reference files of `adaptive`, `navigation-event`, `r8-analyzer` and `testing-setup` | Removed, they install unpinned text |
| `simplify-changes/SKILL.md` | One reader checks the four concerns instead of starting four subagents |
| `compose-performance/SKILL.md`, `kotlin-control-flow/SKILL.md`, `kotlin-concurrency-and-flow/SKILL.md` | Replaced or removed links to the `gradle-run` skill, which is not vendored, with the project commands |

Where the project does not follow a skill, `docs/STANDARDS.md` says so.
