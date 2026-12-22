---
ticket: T76
issue: 76
title: "[Bug] Changing or removing the preset picture of an existing chore is never sent to the server"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/76
branch: bug/T76_multi-device-fixes
last_pass: 2026-12-22
passes: 2
verdict: PASS
modes: [multi, single]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, CHORE-08, REVIEW-03, CONN-01, CONN-02, CONN-03, NAV-03, L10N-01, T76-a, T76-b, T76-c]
findings: []
---

## Pass 1 (2026-12-22): PASS

Covers #76, #75, #80, #45 and #68, all multi-device bugs.

- Commit `5ead202` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi, single (shared picture code only). Second client: a script with a parent session
- Gate: ticket ok, modes ok, permissions n/a (no permission touched), re-entry ok, smoke partial (CHORE-02 partial, REVIEW-01 only through the second client), l10n ok, logcat ok (0 FATAL)
- After the pass: two small fixes from the final review (a ledger pull that throws no longer ends the Room updates; a preset changed after a lost create answer stays marked), covered by unit tests, not run on the device again
- Pre-flight: JVM tests 614, failures and errors 0 (core 289, feature/auth 52, feature/dashboard 119, server 138, app/shared 16); iOS simulator tests 482, 0 failed (core 295, feature/auth 52, feature/dashboard 119, app/shared 16); assembleDebug ok; desktop compile ok
- Test changes: ChoreRepositoryPictureDownloadTest, ChoreRepositoryPendingSyncTest, ChoreRepositoryImplTest, AuthRepositoryImplTest, ChoreValidatorTest, UserSelectionViewModelTest, DashboardDisconnectedTest, MainViewModelTest, ChoreDataRoutesTest, DataRoutesAccessTest

### Scenarios
- #45 before the fix: saved members and the banner were already shown offline; after the server returned the list was not loaded again
- ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01 (single), NAV-03 PASS
- CHORE-02 partial: submitted in the app, but the parent's Approve / Decline was not looked at (approved by the second client)
- CONN-01 partial: banner, recovery and re-sync ok; a blocked change was not tapped (unit test only)
- CHORE-08 PASS (#76): preset and removal reach the server with one `ICON_CHANGED` row each; a change by the second client shows without a refresh; a removed picture shows the empty tile
- T76-a Pick a preset while the server is frozen, kill the server, restart it. PASS: shown at once, `not sent yet`, sent by itself after the reconnect
- T76-b The same preset change and removal in single-device mode, then relaunch. PASS: kept, no sync job
- REVIEW-03 PASS (#75): child's points 0, 10 after the approval, 17 after behavior points; both in History, no reload
- CONN-02 PASS (#45): a member added by the second client appears by itself
- CONN-03 PASS (#68): `ChoreSyncWorker` scheduled and run right after the family was created
- T76-c Members request answered with 500 (proxy) during a reconnect. PASS (#80): the member stays listed, message shown in English and Arabic
- L10N-01 PASS for the new message

### Not tested
- Two app installs side by side: the second client was a script
- Pictures of a recurring chore's instances on the device: server and repository tests only
- An app from before this change on the new server: such an app logs and skips the ledger notice (from the code)
- iOS and desktop by hand: unit tests and compile only

## Pass 2 (2026-12-22): PASS

Final code after the review fixes; closes the two partial scenarios of pass 1.

- Commit `7649944`, server on an empty data folder; device `Medium_Phone` API 37, debug build; modes multi. Second client: a script with a parent session
- Gate: ticket ok, modes partial (multi only, single in pass 1), permissions n/a, re-entry n/a, smoke ok, l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: tests and assembleDebug as in pass 1, run on the same code; JVM tests also pass on each of the commits before it

### Scenarios
- ONB-02, AUTH-01, AUTH-02, FAM-01 PASS
- CHORE-02 PASS: child submits, the parent sees Approve / Decline and approves in the app; child at 10 points
- CHORE-08 PASS: preset, then removal, both on the server
- REVIEW-03 partial: 7 behavior points from the second client show on the open parent Overview (17); child dashboard seen in pass 1
- CONN-01 PASS: banner says changes are paused, the behavior buttons are disabled and a tap records nothing; the banner clears by itself after the restart
- CONN-03 PASS: job listed without a relaunch

### Not tested
- The two review fixes themselves on the device: unit tests only (a throwing ledger pull, a lost create answer)
- #45 and #80 again: their code did not change after pass 1
