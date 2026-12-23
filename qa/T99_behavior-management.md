---
ticket: T99
issue: 99
title: "[Feat] Behavior management: child picker, notes, editable list, points given back"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/99
branch: feature/T99_behavior-management
last_pass: 2026-12-23
passes: 1
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, REVIEW-03, BEHAV-01, BEHAV-02, BEHAV-03, BEHAV-04, BEHAV-05, BEHAV-06, BEHAV-07, NAV-01, NAV-02, NAV-03, CONN-01, L10N-01, T99-a, T99-b, T99-c, T99-d]
findings: []
---

## Pass 1 (2026-12-23): PASS

- Commit `138aac6` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (none touched), re-entry ok, smoke ok, l10n ok, logcat ok
- Pre-flight: tests 1289, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok; iOS (with the shared tests) and desktop compile; app/shared tests ok. Rebuilt and reinstalled twice during the pass (Arabic fixes below; message for a behavior another parent removed)
- Test changes: new ParentBehaviorTest (15), BehaviorRepositoryImplTest, BehaviorDataSourceTest, BehaviorPointsTest, BehaviorValidatorTest, BehaviorRoutesTest, SqlBehaviorRepositoryTest; extended DashboardDisconnectedTest, ChildDashboardViewModelTest, TransactionNoteTest, TransactionRepositoryImplTest, ChoreRepositoryImplTest, AuthRepositoryImplTest, FamilyDatabaseTest, DataRoutesAccessTest. Not unit testable: layout of the tab and dialogs (screenshots)

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01 PASS
- BEHAV-01, BEHAV-03 PASS in both modes (02-give-dialog.png, 03-given.png, 05-given-back.png, 13-child-today.png)
- BEHAV-02 PASS, multi (10-choose-child.png); no child at all: hint to add one, single (22-single-nochild.png)
- BEHAV-04 PASS, multi (07-manage.png, 08-add-error.png); server list and 8 audit rows match
- BEHAV-05 PASS, single: emptied, one behavior added, after a relaunch only that one (23-empty.png)
- BEHAV-06 PASS: shown within 2 s; a child session gets 403 for reading and adding
- BEHAV-07, CONN-01 PASS for the open give dialog, the cards and Made up for it (12-paused-tab.png); the Manage buttons by unit test only
- REVIEW-03 PASS for behavior points from a second parent; the approval part was not run
- CHORE-01, CHORE-02, REVIEW-01 PASS in both modes, points counted once; History shows "Chore approved: Dishes" next to the behavior entries
- NAV-01, NAV-02, NAV-03 PASS: chosen child kept, no dialog reopens; after a relaunch no child is chosen
- L10N-01 PASS after a fix (15-ar-child.png, 26-ar-tab2.png, 27-ar-dialog2.png, 28-ar-overview2.png). Fixed: negative totals read "10-"; "Made up for it" was worded for boys only; the confirm button said "grant" for a deduction
- T99-a PASS: server started on a copy of an existing database (7 families, 9 entries): four defaults per family, entries kept
- T99-b PASS: an emptied list stays empty after a server restart
- T99-c PASS: two parents give the same points back at the same time: one entry (201 and 200); a partial give-back gets 400, a child's 403
- T99-d PASS: server frozen (`kill -STOP`), deduction and its give-back both made, server resumed: 2 queued, sent in order, one entry each, total right, no refusal

### Not tested
- iOS and desktop runs: Android only for this ticket, both compile.
- Refused points, and editing a behavior another parent removed, on the device: unit tests only.
