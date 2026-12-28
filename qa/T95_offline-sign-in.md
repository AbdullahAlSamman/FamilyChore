---
ticket: T95
issue: 95
title: "[Feat] Offline sign-in in multi-device mode"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/95
branch: feature/T95_offline-sign-in
last_pass: 2026-12-27
passes: 2
verdict: PASS
modes: [single, multi]
scenarios: [ONB-02, AUTH-01, AUTH-02, AUTH-04, FAM-01, CHORE-01, CHORE-02, REVIEW-01, CONN-06, CONN-07, CONN-09, CONN-11, CONN-12, T95-b, T95-c]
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

## Pass 2 (2026-12-27): PASS

- After the code review fixes. Commit `4b1ad15` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi. Test server on an empty scratch database.
- Gate: ticket ok, modes ok, permissions n/a (no permission touched), re-entry partial (relaunch, end by the system, back from the PIN screen; no tab round), smoke ok, l10n n/a (no string or layout change), logcat ok (0 `FATAL EXCEPTION`)
- Pre-flight: core 868, feature/auth 200, feature/dashboard 346, app/shared 34, server 179, failures 0 (JVM; iOS simulator for core and feature/auth); assembleDebug ok, desktop compiles. App rebuilt and reinstalled four times during the pass, for the fixes below. Only AUTH-04 and AUTH-01 ran on the last build; the others ran before the last changes, which touched only a cancelled sign-in.
- Test changes: ViewOnlySignInTest (12 new, 1 changed), SavedSignInsTest (1), FamilyDatabaseTest (1 new, 1 changed), PinEntryViewModelTest (3)
- Found and fixed in this pass: AUTH-04 first failed, the user stayed signed in after going back, because the ViewModel lives until the back animation ends. A later run left an unused session on the server.

### Scenarios
- ONB-02, FAM-01, CHORE-01, AUTH-02, CHORE-02, REVIEW-01, AUTH-01 PASS (46-family.png, 54-sami.png); the child got 10 pts
- AUTH-04 PASS with system back after 0, 0.05 and 0.1 s and with the arrow after 0.05 s; after 0.2 s the sign-in had finished and the dashboard was open. Picking a child without a PIN 0.8 s after going back keeps the child signed in (61-sami-0.8.png).
- CONN-06 PASS (40-down-wrong.png, 41-down-view-only.png, 55-sami-offline.png)
- CONN-07 PASS without the relaunch (47-locked.png); the right PIN right after the server was back ended the lock
- CONN-09 PASS (45-renewed.png)
- CONN-11 PASS (44-foreign.png), servers swapped with the PIN typed: the id mismatch was logged before the sign-in from saved data
- CONN-12 PASS, also with a port that accepts and never answers: view only for 18 s, no sign-out (42-hang-after-kill.png, 43-sign-in-again.png)
- T95-b PASS: PIN of a single-device family after unpairing. The state (family stored, no mode) was made by editing the DataStore file, because no screen leads there; then relaunch, Single Device, the family, wrong and right PIN (31-wrong.png, 32-single-pin-ok.png).
- T95-c PASS: own PIN changed with the server up; with it down the old PIN is refused and the new one opens

### Not tested
- Device clock set back during a lock: covered by SavedSignInsTest.
- Sign-out or outage while a renewal is on its way: too short to hit by hand; covered by ViewOnlySignInTest.
- iOS and desktop by hand: Android is the QA default.

### Test data left behind
- On the emulator: the single-device family "Testers" and the pairing with the family "Multis" of the scratch server.
