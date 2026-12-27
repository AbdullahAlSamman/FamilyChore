---
ticket: T95
issue: 95
title: "[Feat] Offline sign-in in multi-device mode"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/95
branch: feature/T95_offline-sign-in
last_pass: 2026-12-27
passes: 1
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, CONN-06, CONN-07, CONN-08, CONN-09, CONN-10, CONN-11, CONN-12, T95-a]
findings: []
---

## Pass 1 (2026-12-27): PASS

- Commit `5e6980f` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (no permission touched), re-entry partial (relaunch, Settings and back, end by the system; no full tab round), smoke ok, l10n ok, logcat ok (0 `FATAL EXCEPTION`)
- Pre-flight: tests 1594, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, app/shared, server; JVM and iOS simulator); assembleDebug ok. App reinstalled once during the pass, after the hash cost went from 20,000 to 50,000 rounds.
- Test changes: new SlowPinHashTest (5), SavedSignInsTest (10), ViewOnlySignInTest (17); extended DashboardDisconnectedTest (6 new), AuthRepositoryImplTest, DataStoreTokenStorageTest, ObserveConnectivityUseCaseTest, FamilyDatabaseTest, UserSelectionViewModelTest, PinEntryViewModelTest, MainViewModelTest. The `clearPairing` test of SessionRepositoryImplTest went with the method; ViewOnlySignInTest covers `leaveFamily`.
- One run failed in ViewOnlySignInTest: the virtual clock could end the sign-out timeout before the mock server answered. The test now signs out in real time; no failure since.

### Scenarios
- ONB-02, FAM-01, CHORE-01, AUTH-02 PASS (01-created.png, 03-sami.png)
- CONN-06 PASS (04 to 08, 10-sami-off.png), parent and child without a PIN
- CONN-07 PASS (12-locked.png, 13-locked-restart.png); a sign-in with the server ended the lock
- CONN-08 PASS (11-nora-never.png)
- CONN-09 PASS (09-back.png), also with a sign-in saved at the older hash cost
- CONN-10 PASS (20-ar-refused.png, 21-ar-needs-server.png); also for a child who got a PIN meanwhile (15-refused.png)
- CONN-11 PASS (14-foreign.png) with a child without a PIN: no `/auth/session` or `/auth/pin/verify` request. That no PIN hash is sent is covered by ViewOnlySignInTest.
- CONN-12 PASS (23-after-kill.png, 24-kill-server-back.png)
- AUTH-01, CHORE-02, REVIEW-01 PASS in multi-device mode after the server was back (16-review.png); the child got 10 pts
- ONB-01, AUTH-01 PASS in single-device mode, wrong PIN refused, no banner
- T95-a PASS: Arabic on Settings, the view-only dashboard, Select Profile and the PIN screen; right to left, both new messages translated (18 to 21)
- A whole PIN check offline took 0.21 to 0.30 s (3 sign-ins, from the log)

### Not tested
- The 5-minute lock running out on the device: covered by SavedSignInsTest.
- "Back online" text after a renewed session: gone before the screenshot; covered by DashboardDisconnectedTest.
- Hash time on a slow phone: only the emulator was available.
- iOS and desktop by hand: Android is the QA default; iOS simulator tests pass and desktop compiles.
