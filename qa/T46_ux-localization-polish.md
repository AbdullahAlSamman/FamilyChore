---
ticket: T46
issue: 46
title: "[Enhancement] UX/localization polish from T38 emulator test"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/46
branch: feature/T46_ux-localization-polish
last_pass: 2026-12-27
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, NAV-02, NAV-03, L10N-01, T46-a, T46-b, T46-c, T46-d]
findings: ["proposed: PIN switch row toggles only on the switch", "proposed: fallback server names are not localized", "proposed: single-device Welcome shows the name of a server chosen before"]
---

## Pass 1 (2026-12-27): PASS WITH FINDINGS

- Commit `32e3c1b` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (no permission change), re-entry ok, smoke partial (REVIEW-01 multi), l10n ok, logcat ok
- Pre-flight: tests 1422, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok
- Test changes: new ChoreStatusTextsTest; extended WelcomeViewModelTest, DashboardDisconnectedTest, DiscoveryBroadcasterTest. Not unit testable: the photo proof row (composable only), see T46-b

### Scenarios
- ONB-01 PASS, single; ONB-02 PASS, multi, server picked from discovery instead of typed
- AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02 PASS, single and multi
- REVIEW-01 PASS, single: child 0 to 10 pts, History shows the entry (20-history-ar.png); PARTIAL, multi: status "Approved" seen, points and History not checked
- NAV-02, NAV-03 PASS, multi
- T46-a PASS: chore status as text. Parent and child cards show "To do", "Waiting for review", "Approved"; Arabic "بانتظار المراجعة", "تمت الموافقة" (07-tasks-en.png, 08-child-en.png, 09-child-ar.png, 11-tasks-ar.png, 12-approved-ar.png)
- T46-b PASS: in Add Chore a tap on the "Requires Photo Proof" label turns it on, a tap on the switch turns it off (05-form.png, 06-photo-on.png)
- T46-c PASS: discovery lists `MyMac` and Welcome says "Welcome to MyMac"; before it was `192` (14-discovery.png, 15-welcome-multi.png)
- T46-d PASS: single-device mode has no "Join Existing Family" on Welcome and no invite button on Family (02-welcome-single-en.png, 04-family-single.png); multi-device mode has both, Join opens the scanner and adding a child opens the invite QR code (16-invite-multi.png)
- L10N-01 PASS, single: Welcome, Today, Tasks, Add Chore, Family, History (03-welcome-single-ar.png, 13-form-ar.png, 19-family-ar.png)

### Not tested
- "In progress", "Completed", "Declined" and "Excused" on a card: their mapping is unit tested only.
- A computer without a usable name (falls back to `FamilyChoreServer`): unit tested only.
- iOS and desktop.

### Findings
- proposed: PIN switch row toggles only on the switch. Family tab, child card: a tap on the "PIN" label does nothing, the same problem as T46-b.
- proposed: fallback server names are not localized. Connect Manually saves the English "Manual Server", which Welcome also shows in Arabic; Android discovery has "Unknown Server".
- proposed: single-device Welcome shows the name of a server chosen before (not new). Multiple Devices, choose `MyMac`, back twice, Single Device: "Welcome to MyMac" (18-single-after-multi.png).

### Test data left behind
- The debug build of this branch is installed, its app data cleared as it was before. The server ran from a scratch folder; the repo's server data was not touched.
