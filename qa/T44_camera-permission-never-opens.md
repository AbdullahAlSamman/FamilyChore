---
ticket: T44
issue: 44
title: "[Bug] Android camera never opens after permission grant (photo proof blocked)"
branch: bug/T44_camera-permission-never-opens
last_pass: 2026-12-20
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, ONB-03, ONB-04, AUTH-01, AUTH-02, FAM-01, FAM-02, CHORE-01, PROOF-01, PROOF-02, PROOF-03, PROOF-04, NAV-01, NAV-02, T44-a]
findings: ["#53", "#54", "#55"]
---

# QA report: T44 [Bug] Android camera never opens after permission grant (photo proof blocked)

- Issue: #44 https://github.com/AbdullahAlSamman/FamilyChore/issues/44
- Scenario IDs: see `qa/scenarios.md`

## Pass 1 (2026-12-20)

Back-filled from the session that fixed the bug, before the `verify-android` skill existed.

- Commit: `da68c6e` (uncommitted changes: yes, the T44 fix); device: `Pixel_10_Pro_XL` API 37, debug build
- Mode(s): single, multi
- Verdict: PASS WITH FINDINGS
- Gate: ticket ok, modes ok, permissions ok, re-entry partial (no relaunch), smoke partial (no CHORE-02, REVIEW-01), l10n n/a (no string or layout change), logcat ok (0 FATAL)

### Pre-flight
```
TOTAL: tests 274, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard jvmTest); assembleDebug OK
```
- Test changes for this ticket: ChildDashboardViewModelTest (grant, deny, ask again after deny, cancel resets count), ParentDashboardViewModelTest (grant, deny), QrScannerViewModelTest (retry, deny resets, retry after deny)
- Not unit testable: the remembered callback holder in `RequestCameraPermission.android.kt` (Activity result API); covered by FAM-02, PROOF-01, ONB-03
- Source changed during the pass (concurrent edits: double-tap guard, QR asks on entry); APK rebuilt and reinstalled before ONB-03 / ONB-04

### Scenarios
- ONB-01, AUTH-01, FAM-01, CHORE-01 PASS (single; setup for the checks below)
- FAM-02 PASS (single; `05.png`)
- PROOF-02 PASS (single)
- NAV-01, NAV-02 PASS: no dialog by itself after deny
- PROOF-03 PASS after clearing `USER_FIXED`: Android set it after one deny following `pm revoke` and denied without a dialog (`08.png`)
- T44-a Single Device Add Proof after grant: camera opens and captures; upload then fails (#53)
- ONB-02, AUTH-02, PROOF-01 PASS (multi; upload returned `fileId`, chore PENDING_APPROVAL)
- PROOF-04 PASS (`14.png`)
- ONB-03, ONB-04 PASS (`15.png`)

### Not tested
- Upload spinner (`isUploadingProof`): upload took ~80 ms, too fast to see.
- REVIEW-01 / REVIEW-02 after viewing the proof, CHORE-02, NAV-03: not run in this pass.

### Findings
- #53 Single Device mode cannot submit photo proof (upload goes to localhost)
- #54 Explain a permanently denied camera permission and link to app settings
- #55 Proof viewer Approve button wraps per letter; family card PIN label overlapped

### Test data left behind
- Server: family "Camtest" (Mama, Sami), chore "Dishes" with one proof waiting for review
