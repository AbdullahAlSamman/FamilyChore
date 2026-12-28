---
ticket: T110
issue: 110
title: "[Feat] Reward Store: parents manage rewards, children redeem points"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/110
branch: feature/T110_reward-store
last_pass: 2026-12-28
passes: 3
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, REWARD-01, REWARD-02, REWARD-03, REWARD-04, REWARD-05, REWARD-06, REWARD-07, REWARD-08, L10N-01, T110-a, T110-b]
findings: ["proposed: iOS number keyboard covers Create Family", "proposed: Points card has an empty line in Arabic"]
---

## Pass 1 (2026-12-28): PASS

- Commit `2306591` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (none touched), re-entry ok, smoke ok, l10n ok, logcat ok
- Pre-flight: tests 1682, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok; iOS (with the shared tests) and desktop build ok. Rebuilt and reinstalled once before the last checks (a comment removed, tests added)
- Test changes: new RewardRoutesTest (17), RewardRepositoryImplTest (13, real Room), RewardDataSourceTest, RewardPointsTest, RewardValidatorTest, ParentRewardTest (10), ChildStoreTest (6); extended SyncFamilyUseCaseTest, ChoreRepositoryImplTest, DashboardDisconnectedTest, TransactionNoteTest. Not unit testable: layout of the tabs and dialogs (screenshots)

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02, CHORE-01, CHORE-02, REVIEW-01 PASS in both modes; FAM-01 PASS, single
- REWARD-01 PASS: single in the app (04-form-errors.png, 07-rewards.png), multi for rewards added and removed by the second parent
- REWARD-02 PASS, single (09-store-asked.png); asking also multi
- REWARD-03 PASS, single: reward removed after the request, balance 10 then 25; approved for 20, 5 left, once in History (10-parent-request-short.png, 13-history.png); same after a relaunch. Multi: price changed from 15 to 20 after the request; approved for 15, one row
- REWARD-04 PASS: three approvals by curl and one from the app within 50 ms (server log), one row of -60
- REWARD-05 PASS (20-multi-live.png); cancel or decline after the approval 409, a child approving or removing 403, a device without a user 403
- REWARD-06 PASS (21-conflict.png)
- REWARD-07 PASS for Ask (22-child-paused.png); Take back and the parent's buttons by unit test only
- REWARD-08 PASS (24-refused.png)
- L10N-01 PASS: Store, History, Rewards with an open request (25-ar-request.png), edit and remove dialogs (15-ar-store.png, 16-ar-history.png, 18-ar-form.png, 19-ar-remove.png)
- T110-a PASS: server started on a copy of an existing database (7 families, 9 entries, 17 chores): rewards table extended, all rows kept
- T110-b PASS: a reward removed while the app was disconnected is gone after the reconnect

### Not tested
- iOS and desktop runs: Android only for this ticket.
- A reward list that cannot be loaded, on the device: unit test only.

### Test data left behind
- On the emulator: the pairing with the family "Multis" of a scratch server that no longer runs.

## Pass 2 (2026-12-28): desktop PASS, iOS FAIL

- Commit `96f52a4` (uncommitted changes: no); desktop app on macOS (420x900 window, own data folder, driven in-process); iOS simulator iPhone 18 Pro (iOS 27.0), Debug, `CODE_SIGNING_ALLOWED=NO`, driven with idb; modes single, multi (desktop as parent, iOS as child, on one scratch server)
- Gate: ticket partial (iOS fails), modes ok, permissions n/a, re-entry partial (iOS relaunch only), smoke partial (no CHORE-01, CHORE-02, REVIEW-01), l10n ok, logs partial (no crash; the iOS socket fails, see Findings)
- Pre-flight: no code change since pass 1; `xcodebuild` of iosApp and the desktop build ok
- The iOS flows below ran on a scratch copy with trial fixes for the first two findings, because the committed app cannot be typed into reliably. The fixes are not in the branch

### Scenarios
- Desktop: ONB-01, ONB-02, REWARD-01 (d05.png errors, d06.png pictures), REWARD-02, REWARD-07 (parent's buttons paused, d27.png), L10N-01 (d15.png, d16.png, d26.png) PASS. Approving in single mode writes one row of -20, balance 25 to 5
- iOS, committed app: REWARD-01 FAIL (typed "Cinema", got "a"); REWARD-05 FAIL (a decline on desktop did not show within 30 s, only after signing in again). The dialog stays above the keyboard (i05.png)
- iOS, trial fixes: REWARD-01, REWARD-02 single PASS; REWARD-05 PASS (decline, approval and a new price show live; one row of -15); REWARD-07 PASS for the pause message (i22.png); L10N-01 PASS (i14.png, i15.png, i16.png)
- REWARD-02 taking back a request PASS on iOS, live on desktop

### Findings
None come from this ticket's code; the first two break the Reward Store on iOS.
- proposed: iOS loses letters typed in dialogs (high). Reward, behavior and chore dialogs: "Cinema" gives "a", "Kindness" "dss", "Dishes" "sse", also with slow single taps. Fields outside dialogs are fine. The child PIN dialog uses the same pattern, not tested. Holding the text in the dialog fixed it in the trial
- proposed: iOS never receives live changes (high). `ChoreDataSource.observeChoreSync` emits from the socket's coroutine: "Flow invariant is violated". The socket closes on the first message, and changes arrive only at the next sign-in. `channelFlow` fixed it in the trial
- proposed: iOS number keyboard covers "Create Family" and has no key to close it (medium). Way out: tap a text field, then return
- proposed: Points card has an empty line under the number in Arabic, seen on iOS and desktop (low)

### Not tested
- A physical iPhone, a Release build, the packaged desktop app, window resizing
- REWARD-03, REWARD-04, REWARD-06, REWARD-08 on iOS and desktop: shared code, checked on Android
- Joining by QR on iOS: the simulator has no camera, so it was paired through the server's API

### Test data left behind
- None in the user's data: own desktop folder and own simulator `T110-qa`

## Pass 3 (2026-12-28): PASS WITH FINDINGS

- Commit `e0bc5ab` (uncommitted changes: yes, the fixes for the two iOS findings of pass 2); iOS simulator iPhone 18 Pro (iOS 27.0), desktop app and Android emulator, debug builds; mode multi (one scratch server)
- Gate: ticket ok, modes partial (multi only), permissions n/a, re-entry n/a, smoke n/a, l10n partial (typing on Android in Arabic), logs ok
- Pre-flight: tests 1707, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard with iOS, server); assembleDebug, desktop and iosApp build ok
- Test changes: new ChoreSyncSocketTest (1, `iosTest`, real iOS engine), DialogTextFieldTest (3, `jvmTest`). With the old code the socket test and two of the field tests fail

### Scenarios
- T110-c FIXED. Text typed in a dialog on iOS stays complete: reward name and description, behavior name, chore name (i30.png), child PIN (i32.png, at most 8 digits)
- T110-d FIXED. Changes from desktop show at once on the iOS child: decline, approval (balance 10 to 3, one row of -7), behavior points. No reconnect in the log
- REWARD-01 PASS on iOS
- REWARD-06 PASS on iOS against desktop: the other parent's name is loaded, the own price stays, saving again works (i31.png)
- Android PASS: reward form and behavior note with the new field (26-android-form.png); desktop PASS: reward name and behavior note

### Findings
- Open from pass 2: the iOS number keyboard over "Create Family", the empty line on the Points card in Arabic

### Not tested
- A physical iPhone, a Release build, single-device mode on this build

### Test data left behind
- On the emulator: the pairing with the family "Multis" of a scratch server that no longer runs. The simulator `T110-qa` is deleted
