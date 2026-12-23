---
ticket: T101
issue: 101
title: "[Tech] Sync strategy: no missed changes, one sync path, server time"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/101
branch: tech/T101_sync-strategy
last_pass: 2026-12-23
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, NAV-03, CONN-01, SYNC-05, SYNC-06, SYNC-07, L10N-01, T101-a, T101-b]
findings: ["#46"]
---

## Pass 1 (2026-12-23): PASS WITH FINDINGS

- Commit `1f9c4e2` (uncommitted changes: yes, READMEs and scenarios only); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions partial (camera granted; deny path not touched), re-entry partial (relaunch; no tab or settings round trip checked), smoke ok, l10n ok, logcat ok
- Pre-flight: tests 1354, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, app/shared, server); assembleDebug ok; iOS tests and desktop compile
- Test changes: new SyncFamilyUseCaseTest; extended ChoreRepositoryImplTest, ChoreRepositoryPendingSyncTest, SafeCallTest, FamilyDatabaseTest, DashboardDisconnectedTest, ChildDashboardViewModelTest, ChoreRulesTest, ChoreDataRoutesTest, DataRoutesAccessTest, BehaviorRoutesTest

### Scenarios
- ONB-02, AUTH-01, AUTH-02, CHORE-01, CHORE-02, REVIEW-01 PASS, multi; ONB-01, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01 PASS, single (32-single-approved.png)
- NAV-03 PASS, multi
- CONN-01 PARTIAL, multi: banner and recovery seen; the blocked change was not tried on the device (covered by DashboardDisconnectedTest)
- SYNC-05 PASS: approval and points made before the app was back show without Refresh (10-back.png); the member part was not checked live, only at the next sign-in
- SYNC-06 PASS: child and PIN switch follow within 2 s (03-family-after.png, 04-pin-off.png)
- SYNC-07 PASS, server in Asia/Dubai, device in Europe/Berlin; for the decline `created_at` and `status` were set directly in the scratch database, because a chore created after its window gets the next day's: late submission and late photo refused with the message (11-late.png), chore stays open; a decline sent as "try again" is recorded as rejected, one -3 entry, and the app shows it (19-declined-late.png)
- L10N-01 PASS for the new message (25-ar-late.png)
- T101-a PASS (#94): a proxy turned the status `PENDING` into the unknown `ON_HOLD`: the other chores stay listed, the two are hidden (20-unknown.png) and return once the proxy is gone (21-known.png)
- T101-b PASS: an entry sent with `timestamp` 1 is stored with the server's time

### Not tested
- iOS and desktop runs: Android only for this ticket, both compile.
- Android background sync (`ChoreSyncWorker`): compiled; the use case it calls is unit tested.
- A real second phone: the second device was played by API calls.

- SYNC-01 to SYNC-04 (frozen server): the queue is covered by ChoreRepositoryPendingSyncTest, including a late submission refused after an outage.

### Findings
- #46 Chore statuses are shown as raw enum names, also in Arabic (known, not changed here)

### Test data left behind
- The debug build of this branch is installed for the emulator's owner profile; its app data was kept. The pass ran in a separate Android user and a scratch server folder; the user was removed, `server/data` was not touched.
