---
ticket: T110
issue: 110
title: "[Feat] Reward Store: parents manage rewards, children redeem points"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/110
branch: feature/T110_reward-store
last_pass: 2026-12-28
passes: 1
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, REWARD-01, REWARD-02, REWARD-03, REWARD-04, REWARD-05, REWARD-06, REWARD-07, REWARD-08, L10N-01, T110-a, T110-b]
findings: []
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
