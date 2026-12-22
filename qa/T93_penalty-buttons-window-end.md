---
ticket: T93
issue: 93
title: "[Bug] Penalty buttons do not appear when the time window ends while Tasks is open"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/93
branch: bug/T93_penalty-buttons-window-end
last_pass: 2026-12-23
passes: 1
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, CHORE-12, REVIEW-01, NAV-02, NAV-03, L10N-01]
findings: []
---

## Pass 1 (2026-12-23): PASS

- Commit `d4b0901` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi (server on an empty data folder)
- Gate: ticket ok, modes ok, permissions n/a (no permission touched), re-entry ok (Settings round trip, relaunch), smoke ok, l10n ok, logcat ok (0 FATAL)
- Pre-flight: JVM tests 675, failures and errors 0 (core 317, feature/auth 58, feature/dashboard 138, app/shared 16, server 146); iOS simulator tests of core (323) and feature/dashboard (138), 0 failed; assembleDebug and desktop compile ok
- The emulator closed during the multi pass; the last CHORE-12, NAV-03 and L10N-01 ran after a restart with the same build and a new family
- Test changes: ChoreWindowTest (2 new), ParentDashboardViewModelTest (3 new); `FakeTimeProvider` can follow the test scheduler. Without the wait 2 of the new ViewModel tests fail, without its one-minute limit 1 fails

### Scenarios
- ONB-01, FAM-01, CHORE-01 (single); ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01 (multi) PASS
- CHORE-12 PASS (#93, single): windows until 23:10 and 23:15, parent on Tasks, screen only read, never touched. Hint and buttons on the first chore at 23:11:00, on the second when 23:16 began (07_auto_1.png, 07_auto_2.png). Apply penalty gives REJECTED and -5, Excuse gives EXCUSED and no points
- CHORE-12 PASS (#93, multi, Arabic): created at 23:57 with a window until 00:00, so it counts for the next day. No hint in the reads up to 00:00:58, hint and buttons in the one at 00:01:01, screen not touched (22_multi_ar_auto.png). Apply penalty gives REJECTED, and one PENALTY entry of -5 on the server
- NAV-02 PASS: both chores keep their buttons after Settings and back; NAV-03 PASS
- L10N-01 PASS for the Tasks tab with hint and buttons; the status names are still English, known in #46

### Not tested
- CHORE-12, parts this change does not touch: the child's Today after the decision, a missed chore left alone until the next day, Excuse in multi mode
- A phone that really sleeps past the window end: an emulator does not stop its clock, so unit test only (clock hours ahead, one minute of waiting)
- iOS and desktop by hand: unit tests and compile only
