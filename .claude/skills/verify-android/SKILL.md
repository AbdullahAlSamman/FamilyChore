---
name: verify-android
description: |
  FamilyChore quality gate for checking a ticket on the Android emulator. First a unit-test pre-flight (scoped `jvmTest` / `:server:test` + `assembleDebug`), then scripted adb scenarios (install, permissions, server + `adb reverse`, logcat), then a per-ticket QA report `qa/T{n}_{slug}.md` with the ticket number, issue title, every scenario tested and its result. Use this skill whenever you run, install, launch, screenshot or click through the app on the emulator or a device, verify a fix or feature "on Android", "through adb", "on the emulator", reproduce a bug manually, or finish a ticket that changed app or UI code, even if the user does not ask for a report. Also use it when the user asks "did you test it", "what did you test", or for a QA/test report of the current ticket. Not for server-only or docs-only work, plain unit-test runs, committing, or the desktop app. Android only; iOS checks are deferred.
---

# Verify on Android (quality gate + QA report)

Manual emulator passes found most of this project's bugs (#42-#46, the T44 follow-ups), but they were easy to do halfway and the results lived only in chat. This skill makes every pass repeatable and leaves a written record next to the ticket: what was built, which tests ran, which scenarios were tried, what failed, and what was out of scope.

Work through the five stages (0 to 4) in order. A stage can end early (for example, the pre-flight fails); write that into the report and stop, rather than skipping ahead.

## Stage 0: Identify the ticket

- Branch name gives the ticket: `<prefix>/T<n>_<slug>` (prefixes `feature/`, `bug/`, `tech/`, `plan/`). On `develop` or a branch without `T<n>`, ask which ticket this pass belongs to.
- `gh issue view <n> --json title,url,body` gives the issue title, URL, and its Steps / Fix direction, which become the ticket scenarios.
- Report path: `qa/T<n>_<slug>.md` at the repo root, one file per ticket. A second pass appends `## Pass <k>` and keeps the old one; the history is the point.
- Scope: if the change touches no app or UI code (server-only, docs, build), run Stage 1 only and set the verdict to `PREFLIGHT ONLY` with that reason.
- Pick scenarios now: map the issue's Steps / Fix direction to IDs in `qa/scenarios.md`, plus the smoke set listed there. Anything the catalogue lacks gets an ad-hoc ID in the report (`T<n>-a`); if it will be needed again (a new user flow), add it to the catalogue in the same change.

## Stage 1: Unit-test pre-flight

The emulator pass only makes sense on code that compiles and passes its own tests. A failure here is cheaper to read than a crash on the device.

1. Find touched modules: `git diff --name-only develop...HEAD` plus `git status --short` (uncommitted work counts).
2. Map them to tasks; prefer JVM and Android tasks, skip iOS (`allTests`, `iosSimulatorArm64*`):
   - `core/` -> `:core:jvmTest`
   - `feature/auth/` -> `:feature:auth:jvmTest`
   - `feature/dashboard/` -> `:feature:dashboard:jvmTest`
   - `server/` -> `:server:test`
   - always `:app:androidApp:assembleDebug`
   - a change in `core` can break every consumer, so add the feature modules' `jvmTest` too.
3. Run them in one Gradle call, then `scripts/qa_init.sh <modules...>`. It creates the report (or the next pass) with front matter, issue title + link, commit, device API and the test totals from the JUnit XML already filled in (Gradle `-q` prints nothing on success, so the XML is the evidence). `scripts/test_summary.sh` gives the same totals on their own.
4. Test coverage check (project rule: every change ends with unit tests). For each module with changed production code under `src/*Main`, check that `src/*Test` changed too. If not, note it in the report as a gap and tell the user. Behaviour that lives only in composables or platform code (e.g. an `androidMain` permission launcher) cannot be unit tested; say so in the report instead of inventing a test.
5. Any failure: stop, record the failing test names and the first decisive error line, and fix or ask the user. Do not start the emulator on a red build.

## Stage 2: Emulator setup

- Device: AVD `Pixel_10_Pro_XL`. Check `adb devices` first; reuse a running emulator. If the CLI emulator refuses the AVD ("not compatible with this emulator ... QEMU version"), the AVD was last started by Studio Canary: ask the user to start it from Studio instead of fighting it.
- Install: `adb install -r app/androidApp/build/outputs/apk/debug/*.apk` (app id `org.aals.family.chore`, activity `.MainActivity`). Rebuild and reinstall if sources changed after the build, including edits made by someone else during the session; note the rebuild in the report.
- Multi-device scenarios need the server: run `./gradlew :server:run` in the background, wait for `Responding at http://0.0.0.0:8080`, then `adb reverse tcp:8080 tcp:8080`; in the app use Multiple Devices, then Connect Manually with `http://10.0.2.2:8080`.
- Test data: `adb shell pm clear org.aals.family.chore` resets the app (also resets runtime permissions). Only clear when the data on the device is test data you created or the app was fresh; otherwise ask. Record server families you create (they stay in the server database).
- Drive the UI with `scripts/ui.sh` (dump, tap by text, type, screenshot, logcat check). See `references/adb-tips.md` for keyboard, permission and matching quirks before you fight them.

## Stage 3: Scenarios (the gate)

Record each scenario in the report as you go (`PROOF-02 PASS`), not at the end: results written during the run are more accurate than remembered ones. The gate line in the report covers the seven areas below, each `ok`, `partial`, `n/a (<reason>)` or `fail`. Skipped is fine when it does not apply; silent omission is not.

1. **Ticket scenarios**: every step from the issue's Steps to reproduce and Fix direction. Include the happy path and at least one deny, error or edge path.
2. **Both modes when the ticket touches shared flows**: Single Device and Multiple Devices behave differently (local Room vs. server); test the one the ticket is about, and the other when the change is in shared code.
3. **Permissions** (camera etc.): revoke before testing (`adb shell pm revoke <app> android.permission.CAMERA`). Test grant and deny. Android may set `USER_FIXED` after one deny and then answer "denied" without a dialog; check `dumpsys package <app> | grep CAMERA` and clear with `pm clear-permission-flags <app> android.permission.CAMERA user-fixed user-set` before concluding the app is broken.
4. **Re-entry**: tab switch, Settings and back, app relaunch. Nothing should pop up or repeat by itself, and state should survive.
5. **Regression smoke**: the smoke set in `qa/scenarios.md`, on the role the ticket touches.
6. **Localization** on screens the ticket touched: switch to Arabic (globe/EN-AR button) and check RTL layout and that no raw English or enum names show.
7. **Logcat**: `scripts/ui.sh logcat` after each scenario group; any `FATAL EXCEPTION` fails the gate. Quote the shortest decisive lines (e.g. `Failed to upload photo proof: NO_INTERNET`), not whole dumps.

Screenshots: take them at decision points (dialog shown, result screen) and look at them; the accessibility dump misses layout bugs such as wrapped buttons or overlapping labels. Keep screenshots in the session scratchpad; the report names them but they are not committed unless the user asks.

## Stage 4: Report and cleanup

- Fill the remaining `TBD`s (verdict, gate line, not tested + why) following `references/report-template.md`, then update the front matter to the latest pass (`last_pass`, `passes`, `verdict`, `modes`, `scenarios`, `findings`), so `grep` across `qa/` stays accurate.
- Findings: the details belong in GitHub issues, not in the report. Draft each one in the house format (Problem / Cause / Steps / Fix direction) and offer to file it with `gh issue create`; do not file without asking. Filed: the report keeps `#<n> <title>`. Not filed yet: `proposed: <title>` with one line of problem and one of steps.
- Cleanup what you started, by its task id: the server, any emulator you booted, `adb reverse --remove tcp:8080`. Leave an emulator the user started running.
- The report is committed with the ticket's other changes, under the ticket's `T<n>:` prefix, only when the user asks for commits.
- Pull request: when a PR is opened for the ticket (by the user's `/ship` or on request), its body gets a `## QA` section with the verdict, the gate line, the findings as issue links, and the report path. The report file stays the only full copy.
- In chat, give the verdict, the failures and findings, and the report path; do not paste the whole report.

## Bundled files

- `scripts/ui.sh`: adb helper (`dump`, `tap`, `tapxy`, `type`, `shot`, `logcat`, `boot-wait`). Run `scripts/ui.sh help`.
- `scripts/qa_init.sh`: creates the report or the next pass with the routine parts filled in (front matter, issue, commit, device, test totals). Override the ticket with `QA_TICKET=<n>`.
- `scripts/test_summary.sh`: totals and failing test names from `build/test-results` for the given modules.
- `qa/scenarios.md` (repo, not the skill folder): scenario catalogue with IDs and the smoke set.
- `references/report-template.md`: front matter fields, pass section rules, an example pass.
- `references/adb-tips.md`: Gboard autocorrect, hidden buttons behind the keyboard, text matching, permission flags, emulator version mismatch.
