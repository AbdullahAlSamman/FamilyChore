---
ticket: T72
issue: 72
title: "[Bug] Monthly chores, and weekly ones with no day chosen, are generated every day"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/72
branch: bug/T72_common-fixes
last_pass: 2026-12-22
passes: 3
verdict: PASS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, AUTH-03, FAM-01, FAM-04, CHORE-01, CHORE-02, CHORE-09, CHORE-10, CHORE-11, CHORE-12, PROOF-01, PROOF-04, PROOF-06, REVIEW-01, REVIEW-02, NAV-03, L10N-01, T72-a, T72-b, T72-c, T72-d, T72-e, T72-f]
findings: []
---

## Pass 1 (2026-12-22): PASS

Covers #72, #82, #74, #83, #81, #79, #55, #66 and #65.

- Commit `afae863` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; iPhone 18 Pro simulator iOS 27.0, Debug build; desktop rendered offscreen; modes single, multi. Second client: a script with a parent session
- Gate: ticket ok, modes ok, permissions n/a (camera granted up front, no permission code touched), re-entry partial (relaunch and reconnect, no Settings round trip), smoke ok, l10n ok, logcat ok (0 FATAL)
- Pre-flight: JVM tests 642, failures and errors 0 (core 301, feature/auth 55, feature/dashboard 129, server 141, app/shared 16); iOS simulator tests 507, 0 failed (core 307, feature/auth 55, feature/dashboard 129, app/shared 16); assembleDebug, desktop compile and iOS app build ok
- Rebuilt and reinstalled twice during the pass: 4 dp between wrapped buttons in the proof dialog; Select Profile creates today's instances in single-device mode. After the second one only AUTH-03 was run again. A third build with the two fixes found on the way (T72-e, T72-f) was checked for those two only
- Test changes: FilterChoresForUserUseCaseTest (moved to core), ChoreGenerationPlanTest, ChoreValidatorTest, ChorePointsTest, ChoreRepositoryPendingSyncTest, UserSelectionViewModelTest, ParentDashboardViewModelTest, ChildDashboardViewModelTest, TransactionNoteTest (new), RecurringChoreRoutesTest, SqlChoreRepositoryTest
- Not unit testable: the layouts (#55, T72-e), the packaged runtime (T72-f), desktop `LanguageProvider` (#66), loading and launch screen (#65); checked by eye

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, NAV-03 PASS
- CHORE-09 PASS in both modes (#72): one instance today, none tomorrow
- CHORE-10 PASS (#72): message in the form, saved after choosing Friday, no instance on a Tuesday; the server answers 400 without a day
- AUTH-03 PASS in both modes (#82): badge equals the number of open chores on Today. Single: first run missed a recurring chore until a dashboard was opened (badge 1, Today 2); fixed, then a new daily chore showed 1 before any login. Multi: 3 and 3
- CHORE-11 PASS (#74, single): window 05:00-06:00, penalty 5, declined at 07:05: REJECTED, child at -5; the server answers 400 for 5000
- PROOF-06 PASS (#81): upload answered with 500 (proxy), message shown, chore PENDING; the second photo is submitted (PROOF-01)
- FAM-04 PASS (#79, multi): dialog and typed PIN survive a server restart; after Save the child still needs no PIN
- PROOF-04 PASS (#55): Cancel, Decline and Approve stay whole in English and Arabic, also at font scale 1.8
- T72-a Family card of a child in English, Arabic and at font scale 1.8. PASS (#55): PIN label and switch on their own line
- T72-b History with an approval, a behavior, a decline and an entry stored as "Chore Approved: Old one". PASS (#83): all in the chosen language, the old entry reads like a new one
- T72-c iOS start, screenshots every 0.4 s, first start after install and restart. PASS (#65): app name from the first frame on; with only the Compose loading screen it was still white for about 1 s (restart) to 6 s (first start)
- T72-d Desktop `App()` rendered offscreen, EN/AR tapped on Choose Your Setup, plus a dialog. PASS (#66): Arabic text and mirrored layout
- T72-e Tasks tab at font scale 1.8 and 1.0. PASS (same cause as #55): Add Chore, Approve and Decline are whole; before the fix they broke by letter. Not seen: the task card with View Proof as a third button, or its buttons wrapping to a second line
- T72-f Packaged desktop app (`createDistributable`) started with an empty home folder. PASS: no error in its log. Before the fix it logged `ClassNotFoundException: sun.misc.Unsafe`; the packaged runtime lacked `jdk.unsupported`
- L10N-01 PASS for the Add Chore form, picture dialog, family card, proof dialog and History; the status names (`PENDING`) are still English, known in #46

### Not tested
- A real desktop window: the Mac was locked, so the same `App()` was rendered offscreen
- FAM-04 in single-device mode, PROOF-06 message in Arabic: unit test and string only
- A Release build on iOS
- An app from before this change on the new server: its weekly chore without a day is refused (from the code and the route test)

## Pass 2 (2026-12-22): PASS

Penalty rule from the code review: Decline and missed chores look at the due day, not only at the time of day.

- Commit `ef9aac3` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi. Chores with a window that had already ended were written into the test server's database
- Gate: ticket ok, modes partial (single: unit tests only), permissions n/a, re-entry ok (relaunch), smoke partial (AUTH-01, AUTH-02 only), l10n ok, logcat ok (0 FATAL)
- Pre-flight: JVM tests of core, feature/auth, feature/dashboard and server ok; iOS simulator tests of core and feature/dashboard ok; assembleDebug ok
- Test changes: ChoreWindowTest (new), ChorePointsTest, ChoreRepositoryPendingSyncTest, ParentDashboardViewModelTest, ChoreRulesTest, ChoreDataRoutesTest

### Scenarios
- AUTH-01, AUTH-02 PASS
- CHORE-12 PASS: hint and both buttons only on the chores whose window was over, not on one due later today; Apply penalty gives REJECTED and -5, Excuse gives EXCUSED and no points, one audit row each with the parent as actor; no Submit for the child
- REVIEW-02 partial: decline after the window gives REJECTED and -5; decline on a later day and before the window ends: unit tests only
- L10N-01 PASS for the hint and both buttons; the status names are still English, known in #46

### Not tested
- A window that ends while Tasks is open: the buttons appear after a tab switch or a chore change (unit test), not by themselves
- An app from before this change next to an EXCUSED chore: it cannot read the chore list (from the code)

## Pass 3 (2026-12-22): PASS

A chore without a due date now counts from its first window; in pass 2 it still depended on the time of day.

- Commit `a25bd25` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi, fresh family
- Gate: ticket ok, modes partial (single: unit tests only), permissions n/a, re-entry n/a, smoke partial (ONB-02, AUTH-01, FAM-01, CHORE-01 only), l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: JVM tests of core, feature/auth, feature/dashboard and server ok; iOS simulator tests of core and feature/dashboard ok; assembleDebug ok
- Test changes: ChoreWindowTest, ParentDashboardViewModelTest

### Scenarios
- CHORE-12, REVIEW-02 PASS without a due date: created two days earlier (set in the test database), window 22:00-23:00, decided at 06:49. Apply penalty on the open chore and Decline on the submitted one both give REJECTED and -5
