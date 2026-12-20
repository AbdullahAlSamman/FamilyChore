---
ticket: T51
issue: 51
title: "[Bug] Chores that never reached the server are never re-sent and cannot be updated"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/51
branch: bug/T51_pending-sync-chores-transactions
last_pass: 2026-12-20
passes: 2
verdict: PASS
modes: [multi]
scenarios: [ONB-02, FAM-01, CHORE-01, AUTH-01, AUTH-02, CHORE-02, SYNC-02]
findings: ["#59", "#60"]
---

## Pass 1 (2026-12-20): PASS WITH FINDINGS

- Commit `ed16cf7` (uncommitted changes: yes, the T51 work); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions n/a (no permission change), re-entry ok, smoke ok, l10n partial (refusal snackbar seen in EN only; raw status enums are #46), logcat ok (0 FATAL)
- Pre-flight: tests 336, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok; app data cleared (schema v1 edited in place)
- Test changes: ChoreRepositoryPendingSyncTest (13, new), TransactionRepositoryImplTest (+6), ChoreRepositoryImplTest (500 now queued), DashboardDisconnectedTest (+4), SqlTransactionRepositoryTest (+2), IdValidationRoutesTest (+2)

### Scenarios
- ONB-02, FAM-01, AUTH-01, AUTH-02, CHORE-02, REVIEW-01 PASS (multi)
- CONN-01 PASS: stopping the server shows the banner at once and Save Chore is disabled (sync01_saved_server_down.png)
- SYNC-01 PASS: "Frozen trash" queued after REQUEST_TIMEOUT, on the server once after resume
- SYNC-02 PASS: child submit and parent approve queued while frozen; server PENDING_APPROVAL then APPROVED, one bonus. The frozen server also handled the timed-out POST on resume; the app's retry got "already recorded; retry ignored" and points stayed right (20, not 30)
- SYNC-03 PASS: award queued, app force-stopped, relaunch sent `1 queued transaction(s)`; server already had it (retry ignored); Lina 35 pts on both
- SYNC-04 PASS: queued chore refused (409), removed, snackbar shown (refused_1.png)
- T51-a PASS: same transaction POST by curl gives 201 then 200, another family's id 409; stored once, points +1
- NAV-02, NAV-03 PASS (Settings round trip, relaunch in SYNC-03)
- L10N-01 PARTIAL: Arabic Tasks tab RTL and strings ok (l10n_ar_tasks.png); status shows raw `APPROVED` (#46)
- ONB-01, FAM-01, CHORE-01, CHORE-02, REVIEW-01 PASS (single): award and approve work, 0 HTTP requests in logcat

### Not tested
- Arabic refusal snackbar on device: a refusal needs a server kill and restart race; the AR strings are in `values-ar` but were not seen on the device (`LocalizationTest` is an empty placeholder and checks nothing).
- Refused status change and refused transaction on device: covered by unit tests only.

### Findings
- #59 [Bug] Add Chore form keeps the previous chore name after saving
- #60 [Tech] LocalizationTest is a placeholder: check EN/AR string key parity
- Seen, already tracked as #45: with the server down, the PIN screen says "Cached server is unreachable" and parent login fails.

### Test data left behind
- Server: family "Syncqa" (`34a60655-...`, Dad, Lina, 2 chores, 4 transactions incl. "qa curl"); chore "Id squatter" (`6e3d71ca-...`) added to the existing "Camtest" family by SYNC-04.
- Emulator: Single Device family "Solo" (app data).

## Pass 2 (2026-12-20): PASS

- Commit `ed16cf7` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build rebuilt and reinstalled after the held-points change (app data cleared, schema edited again); modes multi
- Gate: ticket ok, modes partial (multi only; single-device code path unchanged since Pass 1), permissions n/a, re-entry n/a (covered in Pass 1), smoke ok, l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: tests 344, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok
- Test changes: TransactionRepositoryImplTest (+6 held points), ParentDashboardViewModelTest (+2, approve bonus held, decline penalty held)

### Scenarios
- ONB-02, FAM-01, CHORE-01, AUTH-02, CHORE-02, AUTH-01 PASS
- SYNC-02 PASS: approve while frozen; the bonus was saved but not sent (no POST attempt) while the approval was queued; after resume the approval was sent, then the bonus; server APPROVED, one bonus, Sami 10 pts

### Test data left behind
- Server: family "Holdqa" (Dad, Sami, 1 chore, 1 transaction).

