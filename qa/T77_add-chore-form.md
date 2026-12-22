---
ticket: T77
issue: 77
title: "[Bug] Add Chore closes without creating the chore when the name or points are invalid"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/77
branch: bug/T77_add-chore-form
last_pass: 2026-12-22
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, CHORE-04, CHORE-05, CHORE-06, REVIEW-01, NAV-03, L10N-01, SYNC-01, T77-a, T77-b, T77-c, T77-d, T77-e]
findings: ["#85"]
---

## Pass 1 (2026-12-22): PASS WITH FINDINGS

Covers #77 and, in the same form, #59, #71, #73 and #78.

- Commit `47faa44` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi (server from `installDist` with its own data folder)
- Gate: ticket ok, modes ok, permissions n/a (no permission change), re-entry partial (relaunch and rotation, no Settings round trip with the form), smoke ok, l10n ok, logcat ok (0 FATAL)
- Pre-flight: JVM tests 577, failures and errors 0 (core 269, feature/auth 47, feature/dashboard 114, app/shared 14, server 133); assembleDebug ok; desktop and iOS compile ok; iOS simulator tests 389, 0 failed (core 275, feature/dashboard 114)
- Test changes: ParentDashboardViewModelTest, WeekdayChipsTest (new), DatePickerDatesTest (new), ChoreValidatorTest, ChoreRepositoryPendingSyncTest, DashboardDisconnectedTest

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, NAV-03 PASS
- REVIEW-01 PASS: points on Overview (single) and one entry on the server (multi); the History tab was not opened
- CHORE-04 PASS (#77; 01, 04)
- CHORE-05 PASS (#59)
- CHORE-06 PASS in both modes (#71): Tuesday stored as day 2, one instance due 22 December (a Tuesday), none for the 23rd
- T77-a Save with no child in the family (#73). PASS: with a valid name only the missing child error shows and no chore is stored (21, Arabic); after adding the first child it is selected by itself (03); behavior cards are disabled without a child, a tap adds no points
- T77-b Due date in New York while UTC is already on the next day (#78). PASS: 21 December is today and can be picked, the 20th cannot, stored as 21 December local midnight (08)
- T77-c Landscape with the custom fields. PASS: form kept, scrolls to Save (13); before, it did not scroll
- T77-d Picture chooser over the form, preset, dismiss, open again. PASS: preset shown in the form (16), empty after dismiss (17)
- SYNC-01 with a double tap on Save and Back while the server is frozen. PASS: spinner, form stays (19), one chore in the app and on the server
- T77-e Server refuses the create (child moved out of the family in the test database). PASS: form stays with "Could not save the chore", no second message (20)
- L10N-01 PASS for the form, name and missing child errors, date picker (10, 11, 21). Known: "Remove Image" (#83) and raw status names are English

### Not tested
- The Arabic text for a failed save on screen
- Draft picture from the gallery: unit tests only
- Time window error and photo proof with the new form: unit tests only

### Findings
- #85 Changing the time zone duplicates recurring chores in single-device mode
