---
ticket: T99
issue: 99
title: "[Feat] Behavior management: child picker, notes, editable list, points given back"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/99
branch: feature/T99_behavior-management
last_pass: 2026-12-24
passes: 3
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, CHORE-01, CHORE-02, REVIEW-01, BEHAV-01, BEHAV-03, BEHAV-05, BEHAV-08, BEHAV-09, BEHAV-10]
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

## Pass 2 (2026-12-23): PASS

- Commit `f186e29` (uncommitted changes: yes, the four fixes from the review); device `Medium_Phone` API 37, debug build; modes multi
- Gate: ticket ok, modes partial (multi only; the fixes are in shared rules and the server), permissions n/a (none touched), re-entry n/a (no change), smoke partial (ONB-02, AUTH-01), l10n partial (Arabic name shown, no string changed), logcat ok
- Pre-flight: tests 1327, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, app/shared, server); assembleDebug, desktop and iOS compile ok
- Test changes: BehaviorPointsTest (1), BehaviorValidatorTest, AuthValidatorTest (1), ChoreValidatorTest (1), BehaviorRoutesTest (2), ParentBehaviorTest (1). Not unit testable: History colors (screenshot)

### Scenarios
- ONB-02, AUTH-01 PASS
- T99-e, BEHAV-03 PASS: a "Rudeness" deduction without a behavior id has Made up for it; given back once, total right; a chore penalty is not listed (30-old-given-back.png)
- T99-f PASS: "كذّب" is accepted by the server and shown on its card
- T99-g PASS: creating a behavior again after it was removed gets 404 and it stays away
- History colors come from the theme and are readable (30-old-given-back.png)

### Not tested
- Typing a name with vowel marks on the device: `adb` cannot type Arabic; unit tests only.

## Pass 3 (2026-12-24): PASS

- Commit `7868801` (uncommitted changes: yes, three fixes from the code review); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (none touched), re-entry partial (relaunch only), smoke ok, l10n ok, logcat ok
- Pre-flight: tests 1395, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, app/shared on JVM and iOS simulator, feature/auth also on the Android host, server); assembleDebug and desktop compile ok. Rebuilt and reinstalled once for that button
- Test changes: ChoreValidatorTest (1), BehaviorRepositoryImplTest (2), BehaviorRoutesTest (1), ChoreIconNameRoutesTest (1), ParentBehaviorTest (4); extended BehaviorDataSourceTest, SqlBehaviorRepositoryTest, DataRoutesAccessTest, ParentDashboardViewModelTest. Not unit testable: layout of the texts (screenshots)

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02 PASS
- BEHAV-08 PASS, multi, English and Arabic (43-conflict.png, 45-ar-conflict.png); in single mode an edit saves at once
- BEHAV-09 PASS, multi, English and Arabic; failure made with a local proxy that answers 500 (42-try-again.png, 47-ar-failed.png)
- BEHAV-10 PASS in both modes, English and Arabic (44-chore-name.png, 46-ar-chore-name.png); the server answers 400 `IS_BEHAVIOR`
- BEHAV-05 PASS, multi: after all were removed and the list was loaded, the empty text and Add behavior show
- BEHAV-01, BEHAV-03, CHORE-01, CHORE-02, REVIEW-01 PASS, multi

### Not tested
- "The behaviors are not loaded yet." on the device: the pull ends too fast to see it; unit test only.
- The iOS and desktop apps themselves: Android only for this ticket; the shared tests ran on the iOS simulator.
