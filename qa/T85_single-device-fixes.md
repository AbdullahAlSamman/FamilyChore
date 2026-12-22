---
ticket: T85
issue: 85
title: "[Bug] Changing the time zone duplicates recurring chores in single-device mode"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/85
branch: bug/T85_single-device-fixes
last_pass: 2026-12-22
passes: 1
verdict: PASS
modes: [single]
scenarios: [ONB-01, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, CHORE-07, PROOF-01, PROOF-02, PROOF-03, PROOF-04, PROOF-05, REVIEW-01, NAV-02, NAV-03, L10N-01, T85-a]
findings: []
---

## Pass 1 (2026-12-22): PASS

Covers #85 and #53, both single-device bugs.

- Commit `e25ae2e` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single
- Gate: ticket ok, modes partial (single only; the shared date rule is covered by the server tests), permissions ok, re-entry ok, smoke ok, l10n ok (no string change), logcat ok (0 FATAL)
- Pre-flight: JVM tests 575, failures and errors 0 (core 279, feature/auth 47, feature/dashboard 115, server 134), app/shared ok; assembleDebug ok; desktop compile ok; iOS simulator tests 400, 0 failed (core 285, feature/dashboard 115)
- Test changes: ChoreGenerationPlanTest, ChoreRepositoryLocalProofTest (new), FilterChoresForUserUseCaseTest, ChoreSchedulerTest

### Scenarios
- ONB-01, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, NAV-03 PASS
- CHORE-07 PASS (#85): created in Berlin on 22 December, then relaunched in Tokyo and London on the same day: one instance for the 22nd and one for the 23rd, both open
- T85-a Move west across midnight (Berlin 02:56 on the 22nd to New York on the 21st), then back. PASS: the child sees one chore for the 21st and the 22nd stays open; back in Berlin only the 21st is rejected, without a deduction
- PROOF-02, PROOF-03 PASS (USER_SET cleared before asking again)
- PROOF-01 PASS (#53): photo in `files/chore_proofs`, chore PENDING_APPROVAL, child can view it (06)
- PROOF-04, PROOF-05 PASS: first photo "Declined, redo requested", second approved, one bonus of 10 points (08, 09)
- REVIEW-01 PASS, also in the child's History tab
- NAV-02 PASS
- L10N-01 PASS for the child's Today tab (11). Known: raw status names are English

### Not tested
- Multi-device mode on the device
- An instance with an id from before #85 on the device: unit test only
- A photo that cannot be saved, on the device: unit test only; the message for it is #81
- Photo proof on iOS and desktop: unit tests only
