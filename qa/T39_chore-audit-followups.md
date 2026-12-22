---
ticket: T39
issue: 39
title: "T32 follow-ups: auth, audit, tenancy scoping, tests"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/39
branch: feature/T39_chore-audit-followups
last_pass: 2026-12-22
passes: 2
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, CHORE-03, REVIEW-01, REVIEW-02, SYNC-02, NAV-03, L10N-01, T39-a, T39-b, T39-c, T39-d, T39-e, T39-f, T39-g, T39-h]
findings: ["#71", "#72", "#73", "#74", "#75", "#76", "#77", "#78", "#79", "#80", "#81", "#82", "#83"]
---

## Pass 1 (2026-12-22): PASS WITH FINDINGS

- Commit `37a4415` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi (server from `installDist` with its own data folder)
- Gate: ticket ok, modes ok, permissions n/a (no permission change), re-entry partial (relaunch only), smoke ok, l10n partial (English ledger notes, see Findings), logcat ok (0 FATAL)
- Pre-flight: JVM tests 534, failures and errors 0 (core 243, feature/auth 47, feature/dashboard 99, app/shared 14, server 131); assembleDebug ok; iOS simulator tests and desktop compile ok
- Test changes: ChoreDataRoutesTest, ChorePointsTest, ChoreRepositoryPictureDownloadTest (new); SqlChoreRepositoryTest, SqlTransactionRepositoryTest, ChoreSchedulerTest, ChoreGenerationPlanTest, ChoreGenerationUseCaseTest, FilterChoresForUserUseCaseTest, TransactionRepositoryImplTest, ChoreImageRepositoryImplTest, ParentDashboardViewModelTest

### Scenarios
The second device was simulated with curl, using parent and child sessions added to the test server's database.
- ONB-02, FAM-01 PASS; AUTH-02, CHORE-02 PASS (Laundry submitted from the app)
- CHORE-03 PASS: pictures uploaded elsewhere appear live on the parent's Tasks tab; a daily chore and its instances share one file; a replaced picture swaps live and the old file is deleted
- REVIEW-01 PASS: approve in the app; server has one entry (id = chore id, admin = parent), app has the same one entry
- REVIEW-02 PASS: decline after the window gives REJECTED and one -3 PENALTY. Decline inside the window: unit and route tests only
- SYNC-02 PASS: approve with the server frozen (`kill -STOP`), then resumed; status and 7 points recorded once on both sides
- NAV-03 PASS: 20 points and four History entries after relaunch
- L10N-01 PARTIAL: Arabic History is RTL; ledger notes are English (finding)
- ONB-01, AUTH-01, CHORE-01 (daily), CHORE-02, REVIEW-01 in single mode PASS: one entry, 10 points, kept after relaunch
- T39-a `chore_audit` has the actor of every change: parent, child, and `system` for generated instances. PASS. The pass showed no row for instances taking a new template picture; fixed after it and covered by SqlChoreRepositoryTest
- T39-b Parent approves on another device: the child's app shows APPROVED live. PASS, but the points follow only after a reload (finding)
- T39-c The app sent no transaction for any decision (points come from the server). PASS

### Not tested
- The local copy of the points while an approval is still queued: not seen, the request was still waiting for its timeout. Unit tested.
- Picking a picture in the app and seeing it on a second app: one emulator only.
- The emulator clock was 12 h behind the server; "today" on the child device was checked in single mode only.

### Findings
None come from T39. #73, #75 and the History part of #83 were seen in this pass, the rest found by code review.
- #71 Weekly chores land one day late: the Add Chore form numbers days from Sunday
- #72 Monthly chores, and weekly ones with no day chosen, are generated every day
- #73 A new chore goes to the parent when no child is selected
- #74 The Add Chore form has no penalty field, so declined chores never cost points
- #75 A child's points do not update live after an approval on another device
- #76 Changing or removing the preset picture of an existing chore is never sent to the server
- #77 Add Chore closes without creating the chore when the name or points are invalid
- #78 Due date picker gives the previous day in time zones west of UTC
- #79 A refresh while the Change PIN dialog is open also turns on "require PIN"
- #80 The member list is emptied when a refresh cannot load the members
- #81 A failed photo proof upload gives the child no message
- #82 The child's badge on the profile list counts chores that are not due today
- #83 Ledger notes and picture dialog texts are English in Arabic

Client review coverage: the client Kotlin sources of PR #34 that still exist, and the ViewModels that replaced `DashboardViewModel`. Not reviewed: its tests, resources and build files.

### Test data left behind
- Emulator app: single-device family Solofam (Mama PIN 1234, Sami). The T40 leftovers (family Workfam) were cleared.

## Pass 2 (2026-12-22): PASS

Checks the fixes for the nine code review findings on PR #84.

- Commit `86495ca` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi (server from `installDist` with its own data folder), single not run
- Gate: ticket ok, modes partial (multi only), permissions n/a (no permission change), re-entry ok (relaunch, sign out and in), smoke partial (review and submit flows), l10n n/a (no new texts), logcat ok (0 FATAL)
- Pre-flight, final code: JVM tests 556, failures and errors 0 (core 262, feature/auth 47, feature/dashboard 100, app/shared 14, server 133); iOS simulator tests 368, 0 failed (core 268, feature/dashboard 100); assembleDebug and desktop compile ok
- Builds: T39-d to T39-g ran before the `addTransaction` fix found in T39-h; the second T39-h run and REVIEW-01 (Rug) ran with it. One later change, removing an unrecorded penalty also while a child is signed in, is unit tested only
- Test changes: ChoreRepositoryPictureDownloadTest, ChoreImageRepositoryImplTest, ChoreRepositoryPendingSyncTest, TransactionRepositoryImplTest, FamilyDatabaseTest, ParentDashboardViewModelTest, ChoreDataRoutesTest, SqlChoreRepositoryTest

### Scenarios
Other devices were simulated with curl, using sessions added to the test server's database.
- T39-d Purge, then install the final build. The pass itself ran with a version 2 schema and a migration, dropped afterwards: the schema stays at version 1 until the first release. PASS: opens at version 1 with the new column, 0 FATAL
- T39-e New picture while the server cannot store it (500), chore already has a server picture. PASS: two uploads fail (the pick and the next load), the new one stays over that load's pull of the old name, is uploaded at the load after the server works, same bytes on both sides; a later picture from another device replaces it and the old file is deleted
- REVIEW-01 PASS: points in the app at once, one entry on the server
- T39-f Decline while the server is frozen and has already rejected the chore. PASS: -3 in the app's database, removed at the next dashboard load, ledgers equal (not checked on screen)
- T39-g An app from before T39 approves (no header) and posts its own entry. PASS: 20 points once
- T39-h Child's submission queued on the parent's device, server killed, parent approves after the restart. First run FAIL: audit right (`on behalf of` the child), but a late socket message cancelled the local points until a reload. Fixed (`addTransaction` holds the entry until the next sync), second run PASS: 47 points on both sides at once
- CHORE-03 PASS (replacement)

### Not tested
- iOS folder move and Windows paths: unit tests only; whether Windows shows a picture from a `C:\...` path is unverified
- One failing download not stopping the others, and points queued before T39: unit tests only
- Arabic, recurring instances, and single-device flows

### Test data left behind
- None: the app data was purged at the end (families Solofam and Fixfam).
