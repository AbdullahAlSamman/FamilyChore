---
ticket: T51
issue: 51
title: "[Bug] Chores that never reached the server are never re-sent and cannot be updated"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/51
branch: bug/T51_pending-sync-chores-transactions
last_pass: 2026-12-21
passes: 4
verdict: PASS
modes: [multi]
scenarios: [AUTH-01, T51-b, T51-c, T51-d, T51-e]
findings: []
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

## Pass 3 (2026-12-20): FAIL

- Commit `bab98b6`, checked out as `tech/T64_ios-parity` (same commit, so the APK ran T51 code; the tree had another session's uncommitted T64 iOS edits); device `Medium_Phone` API 37, debug build installed with `-r` (data kept); modes multi
- Purpose: check the 4 `/code-review` findings on the device. Setups use real server answers; the state was prepared through the server DB (`server/data/familychore.db`) and the app's Room DB (`run-as`)
- Gate: ticket fail (4 bugs confirmed), modes partial (multi only, the findings are server sync), permissions n/a, re-entry n/a, smoke partial (AUTH-01 only), l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: tests 344, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server; results up to date from the T51 build); assembleDebug ok
- Test changes: repro test for finding 4 written in ChoreRepositoryPendingSyncTest and run (passes against the current code, so the bug is real), then removed from the tree; kept outside the repo to flip into the regression test with the fix

### Scenarios
- T51-b FAIL (finding 1): Sweep PENDING_APPROVAL; freeze, Approve (queued, bonus held `awaitsChoreStatus=APPROVED`); `kill -9`, delete the chore on the server, restart. Log `Server refused queued status APPROVED ... (NOT_FOUND)`, then `Sending 1 queued transaction(s)`: server got the +15 BONUS, Sami 25 pts, the chore shows APPROVED (p3_f1_after_sync.png). The 409-and-pull-fails variant needs a request-level proxy and was not run
- T51-c FAIL (finding 2): freeze, Add Chore "Picqa" with a gallery picture, Save. Upload `REQUEST_TIMEOUT`, never retried; the queued create first sent the temp path (`.../temp_<ts>.jpg`), after the restart `.../chore_images/<id>_<ts>.jpg`. Server: `icon_name` = that device path, no file in `storage/<family>/<chore>`, GET image 404
- T51-d FAIL (finding 3): Room row `qa-p3-daily_1797552000000` (instance, due 2 days ago, PENDING, PENDING_CREATE); same id created in "Camtest" first. Parent login: `Updating chore status ... REJECTED`, then `Server refused queued chore ... (CONFLICT); removing it`. No snackbar (p3_f3_load_2.png), "Feed fish" gone from Tasks
- T51-e FAIL (finding 4), unit test only: queued create plus queued submit, server refuses the submit (400), parent declines: result NOT_FOUND ("never saved") while the server has the chore, a second `ChoreStatusChange` refusal, the decline neither sent nor queued

### Not tested
- T51-e on the device: the tap must come after the server is reachable and before the load sync sends the queue; there is no such window without a proxy.

### Findings
- proposed: refused approve still pays the held bonus. `pushStatus` marks the refused row SYNCED with the refused status, so `awaitedChoreOutcome` releases the bonus. Steps: T51-b
- proposed: chore picture added offline never reaches the server. The upload is not queued, and the server keeps a device path. Steps: T51-c
- proposed: system auto-reject deletes a refused queued chore silently (`reportRefusedCreate = false`, `ChoreGenerationUseCase` drops the result). Steps: T51-d
- proposed: refused earlier status read as refused create in `updateChoreStatus`. Steps: T51-e
- Seen, pre-existing, not T51: the server accepts a chore assigned to an unknown user id (201; no FK check)

### Test data left behind
- Server: Holdqa chores "Sweep" (deleted on the server, still on the device) and "Picqa" (device `icon_name`), +15 BONUS; Camtest chore `qa-p3-daily_1797552000000` "Squatter"; Holdqa probe chore `qa-p3-fkprobe` removed.
- Emulator: Holdqa session kept; local Sweep shows APPROVED.

## Pass 4 (2026-12-21): PASS

- Commit `bab98b6` plus the uncommitted fixes for the 4 Pass 3 findings; device `Medium_Phone` API 37, debug build; app data cleared (`confirmedStatus` added to schema v1 in place), Holdqa logged in again; reinstalled with `-r` before T51-d for the cancellation fix; modes multi
- Gate: ticket ok, modes partial (multi only, the fixes are server sync), permissions n/a, re-entry n/a, smoke partial (AUTH-01), l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: tests 355, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, server); assembleDebug ok
- Test changes: ParentDashboardViewModelTest (+1, picture attached after the create, never a temp path), ChoreRepositoryPendingSyncTest (+7: refused status restored when the pull fails, new status after a refused earlier one, system refusal reported, no device path in the create plus upload after it, upload timeout keeps it queued, refused upload drops only the picture, an upload the server will never take does not block the queue), ChoreImageRepositoryImplTest (3, new)

### Scenarios
- AUTH-01 PASS
- T51-b PASS: "Mop" approved while frozen, deleted on the server, restart: `back to PENDING_APPROVAL`, `Cancelling transaction ... (15 points)`, no BONUS on the server, snackbar (p4_b_snackbar.png)
- T51-c PASS: "Pictwo" saved with a picture while frozen: `its picture is sent with the queued create`; after the restart the server has `icon_name` = its file name, the file in storage, GET image 200. The client logged the upload as failed: the sync was cancelled mid-request and the catch read it as an error (bytes had already arrived). Fixed by rethrowing `CancellationException` (`ChoreImageRepositoryImplTest`); re-run on the final build ("Picthree"): upload 200, no "not sent" line, server file and GET 200
- T51-d PASS: queued past instance, id taken by Camtest: `(CONFLICT); removing it`, snackbar "The server refused the task \"Feed bird\" ..." (p4_d_snackbar.png)
- T51-e PASS (unit test only, see Pass 3)

### Not tested
- T51-e on the device (no window without a proxy, as in Pass 3).
- Setup note: a `:server:run` left running through a rebuild answered 500 (`NoClassDefFoundError` for `AuthValidator`) until restarted; not an app bug.

### Test data left behind
- Server: Holdqa chores "Pictwo", "Picthree" (with pictures) and "Mop" (deleted on the server, PENDING_APPROVAL on the device); Camtest "Squatter" chores `qa-p4-daily_`, `qa-p4-daily2_`, `qa-p4-daily3_1797552000000`. Sami's +15 from Pass 3 stays.

