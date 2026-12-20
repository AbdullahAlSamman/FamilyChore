---
name: verify-android
description: |
  FamilyChore quality gate for checking a ticket on the Android emulator: unit-test pre-flight (scoped `jvmTest` / `:server:test` + `assembleDebug`), scripted adb scenarios (install, permissions, server + `adb reverse`, logcat), then a per-ticket QA report `qa/T{n}_{slug}.md` listing every scenario and its result. Use whenever you run, install, launch, screenshot or click through the app on the emulator or a device, verify a fix or feature "on Android", "through adb", "on the emulator", reproduce a bug manually, or finish a ticket that changed app or UI code, even if no report is asked for. Also when the user asks "did you test it", "what did you test", or for a QA/test report. Not for server-only or docs-only work, plain unit-test runs, committing, the desktop app, or iOS.
---

# Verify on Android (quality gate + QA report)

Makes every emulator pass repeatable and leaves a record next to the ticket. Run stages 0 to 4 in order. A stage that ends early (pre-flight fails) goes into the report; stop there, do not skip ahead.

## Stage 0: Ticket

- Branch `<prefix>/T<n>_<slug>` gives the ticket. On `develop` or no `T<n>`: ask.
- `gh issue view <n> --json title,url,body`: Steps / Fix direction become ticket scenarios.
- Report `qa/T<n>_<slug>.md`, one per ticket; a new pass appends `## Pass <k>` and keeps old ones.
- No app or UI change (server-only, docs, build): Stage 1 only, verdict `PREFLIGHT ONLY` with reason.
- Pick scenario IDs from `qa/scenarios.md` plus its smoke set. Missing ones get ad-hoc `T<n>-a`; add to the catalogue if the flow will be needed again.

## Stage 1: Unit-test pre-flight

1. Touched modules: `git diff --name-only develop...HEAD` plus `git status --short`.
2. Tasks (skip iOS): `core/` `:core:jvmTest` (plus the feature `jvmTest`s, consumers can break), `feature/auth/` `:feature:auth:jvmTest`, `feature/dashboard/` `:feature:dashboard:jvmTest`, `server/` `:server:test`, always `:app:androidApp:assembleDebug`.
3. One Gradle call, then `scripts/qa_init.sh <modules...>`: writes the report or next pass with front matter, commit, device and test totals from JUnit XML (Gradle `-q` prints nothing on success).
4. Coverage: a module with changed `src/*Main` and no changed `src/*Test` is a gap; note it, tell the user. Composable/platform-only behaviour: write `not unit testable`, do not invent a test.
5. Failure: record failing tests and the first decisive error line, fix or ask. No emulator on a red build.

## Stage 2: Emulator setup

- `adb devices`; reuse a running emulator. Install `adb install -r app/androidApp/build/outputs/apk/debug/*.apk` (app `org.aals.family.chore`, `.MainActivity`). Sources changed after the build (anyone's edits): rebuild, reinstall, note it.
- Multi-device: `./gradlew :server:run` in background, `adb reverse tcp:8080 tcp:8080`, Connect Manually `http://10.0.2.2:8080`.
- `adb shell pm clear org.aals.family.chore` resets data and permissions; only on test data you created, else ask. Record server families you create.
- Drive with `scripts/ui.sh`. Read `references/adb-tips.md` before fighting keyboard, tapping, permission or emulator-start problems.

## Stage 3: Scenarios (the gate)

Write each result into the report as you go (`PROOF-02 PASS`), not from memory at the end. Gate line covers these seven areas, each `ok`, `partial`, `n/a (<reason>)` or `fail`; never omit one silently.

1. **Ticket**: every issue step, happy path plus at least one deny/error/edge path.
2. **Modes**: the mode the ticket targets; both when shared code changed (Single = local Room, Multiple = server).
3. **Permissions**: `pm revoke` first, test grant and deny. Denied without dialog: check `USER_FIXED` (adb-tips) before calling it an app bug.
4. **Re-entry**: tab switch, Settings and back, relaunch. Nothing pops up by itself; state survives.
5. **Smoke**: smoke set from `qa/scenarios.md` for the touched role.
6. **Localization**: Arabic on touched screens (EN-AR button); RTL ok, no raw English or enum names.
7. **Logcat**: `scripts/ui.sh logcat` after each group; `FATAL EXCEPTION` fails the gate. Quote the shortest decisive line only.

Screenshots at decision points; look at them (the accessibility dump misses wrapped buttons, overlaps). Keep them in the scratchpad; the report names them, they are not committed unless asked.

## Stage 4: Report and cleanup

- Fill the `TBD`s per `references/report-template.md`, delete empty sections, update front matter to the latest pass.
- Findings: details go in GitHub issues (Problem / Cause / Steps / Fix direction); offer `gh issue create`, never file without asking. Report keeps `#<n> <title>` or `proposed: <title>`.
- Clean up what you started, by task id: server, emulator you booted, `adb reverse --remove tcp:8080`.
- Report is committed with the ticket under its `T<n>:` prefix, only when the user asks.
- PR body (on `/ship` or request): `## QA` with verdict, gate line, finding links, report path.
- Chat: verdict, failures, findings, report path. Never paste the report.

## Bundled files

- `scripts/ui.sh`: adb helper (`dump`, `tap`, `tapxy`, `type`, `shot`, `logcat`, `perm`, `boot-wait`); `scripts/ui.sh help`.
- `scripts/qa_init.sh`: report or next pass with routine parts filled; `QA_TICKET=<n>` overrides the ticket.
- `scripts/test_summary.sh`: totals and failing tests from `build/test-results`.
- `qa/scenarios.md` (repo root): scenario catalogue and smoke set.
- `references/report-template.md`: front matter, pass rules, example.
- `references/adb-tips.md`: emulator start errors, keyboard, tapping, permission flags, server.
