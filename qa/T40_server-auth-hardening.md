---
ticket: T40
issue: 40
title: "[Feat] Server auth hardening: real tokens and role/family checks"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/40
branch: feature/T40_server-auth-hardening
last_pass: 2026-12-21
passes: 2
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, ONB-03, ONB-04, AUTH-01, AUTH-02, FAM-01, CHORE-01, CHORE-02, REVIEW-01, NAV-03, L10N-01, T40-a, T40-b, T40-c, T40-d, T40-e, T40-f, T40-g, T40-h, T40-i, T40-j, T40-k, T40-l, T40-m, T40-n, T40-o, T40-p, T40-q]
findings: ["#68", "#69"]
---

## Pass 1 (2026-12-21): PASS

- Commit `a1959f8` (uncommitted changes: no); device `Medium_Phone` API 37, debug build; modes single, multi
- Gate: ticket partial (QR join not driven, see Not tested), modes ok, permissions ok, re-entry partial (NAV-03 only), smoke ok, l10n ok, logcat ok
- Pre-flight: tests 845, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard, app/shared, server); assembleDebug ok; native allTests for core, feature/auth, feature/dashboard, app/shared ok
- Test changes: AuthenticationTest, AuthRoutesTest, DataRoutesAccessTest, PinAttemptLimiterTest, SqlAuthTokenRepositoryTest, PairingManagerTest, ChoreSchedulerTest, ChoreRulesTest, ChoreGenerationPlanTest, AuthRepositoryImplTest, SessionRepositoryImplTest, DataStoreTokenStorageTest, HttpClientFactoryTest, ChoreRepositoryPendingSyncTest, TransactionRepositoryImplTest, MainViewModelTest, CreateFamilyViewModelTest, PinEntryViewModelTest, QrScannerViewModelTest, UserSelectionViewModelTest, WelcomeViewModelTest, ParentDashboardViewModelTest (plus fakes and route tests updated for auth)

### Scenarios
- ONB-02 PASS: Welcome lists no families and `/auth/families` is never called (01); PIN repeat mismatch shows "PINs do not match" (02); dashboard (03)
- FAM-01 PASS (04), CHORE-01 PASS (server `createdBy` = parent), CHORE-02 PASS, REVIEW-01 PASS (BONUS 10, admin = parent)
- AUTH-01, AUTH-02 PASS (child gets a server session without PIN)
- ONB-01 PASS single mode; daily chore instance generated on the device, submit, approve, points (13)
- ONB-03 PASS up to scanner (12), ONB-04 PASS (15; Retry asks again, grant works)
- NAV-03 PASS: relaunch goes to Select Profile, the previous session is revoked on the server
- L10N-01 PASS: Arabic Create Family PIN fields (10), pairing-lost notice RTL (09)
- T40-a Logout revokes the session on the server; member list still loads with the device credential. PASS
- T40-b PIN lockout: 5 wrong PINs, 6th try and the correct PIN refused with "Too many wrong PINs"; server logs the lock; correct PIN accepted after 5 min. PASS (06)
- T40-c Queued change waits for its user: server killed, child submits, parent signs in, child's status stays queued (server untouched); child signs in, it is sent. PASS
- T40-d New status replaces another user's queued one: parent approves a chore with the child's queued submit; log `replaced by`, server APPROVED. PASS (corrected in Pass 2: a submission the server never received was refused with 409; fixed and re-run there)
- T40-e Pairing lost: delete the device's DEVICE token row, relaunch; Welcome with notice EN/AR. PASS (08, 09)
- T40-f Old install re-pair: paired install without `device_token` (develop APK upgraded to branch; repeated by removing only `device_token` from the prefs of a fresh Repairfam pairing), launch: log `device has to join its family again`, Welcome with the pairing-lost notice. PASS (14). Note: `adb install -r` restarts a foreground app by itself; `ui.sh launch` then force-stops it, so the notice is seen only in that first restart
- T40-g curl: create family without PIN 400; data route without token 401; another family's token 403. PASS
- T40-h No bearer token in server logs. PASS
- T40-i WebSocket route `/family/{familyId}/chores/ws` passes `authenticate bearer` for the app's family (server routing log). PASS

### Not tested
- QR join with an invite (no-PIN child to dashboard; PIN member to PIN screen) and a live WebSocket push: the emulator camera image cannot be set from the CLI (`virtualscene-image` not implemented); a Wall image loaded through Extended Controls never came into the virtual camera view, stopped by the user.
- NAV-01, NAV-02: not run this pass.
- Arabic lockout message: string present, screen not checked.

### Test data left behind
- Server DB (`server/data/familychore.db`): families Authtest, Curltest and Repairfam with their users, tokens and chores; one orphan SESSION from a sign-out while the server was down (no expiry).
- Emulator app: multi mode, unpaired, on Scan QR Code; camera virtual scene may still hold the invite image.

## Pass 2 (2026-12-21): PASS WITH FINDINGS

- Commit `a1959f8` (uncommitted changes: yes, the code review fixes); device `Medium_Phone` API 37, debug build; modes single, multi (server run from `installDist` with its own data folder)
- Gate: ticket ok except Not tested, modes ok, permissions n/a (no permission change), re-entry partial (relaunch only), smoke ok, l10n n/a (no string or layout change), logcat ok (0 FATAL)
- Pre-flight: tests 886, failures 0, errors 0 (jvm, iOS simulator, server); assembleDebug ok
- Test changes: RecurringChoreRoutesTest (new), PinAttemptLimiterTest, AuthRoutesTest, DataRoutesAccessTest, ChoreSchedulerTest, ChoreRepositoryPendingSyncTest, TransactionRepositoryImplTest, ChoreGenerationUseCaseTest, HttpClientFactoryTest, DataStoreTokenStorageTest; AuthRepositoryImplTest sign-out test no longer depends on virtual time (failed once on iOS)

### Scenarios
- ONB-01, ONB-02, AUTH-01, AUTH-02, FAM-01 (single), CHORE-01 (single, daily), CHORE-02, REVIEW-01 PASS
- T40-d again, submission never reached the server: child submits with the server down and signs out, server back, parent approves. The submission is sent first, then the approval; server APPROVED, one BONUS. PASS
- T40-j Family data (chores, transactions, chore picture, proof) with a device credential 403, with a child session 200 for the lists; member list with a device credential 200. PASS
- T40-k First child PIN: device credential 403, sibling 403, parent 200. PASS
- T40-l 200 parallel wrong PINs: 5 checked (401), 195 refused (429). PASS
- T40-m `/auth/pair/users` takes the invite code in a POST body; the old GET is 405. PASS
- T40-n Daily chore: 2 instances exist right after the create; an instance serves the template's picture. PASS (curl)
- T40-o Approval made with the server down on top of an unsent submission: sent in order after reconnect, one BONUS. PASS
- T40-p Relaunch without signing in: the background worker logs "No one signed in", sends nothing, succeeds. PASS
- T40-q No PIN field, token field or `/auth` PIN request in logcat across one parent PIN sign-in; no bearer token in server logs. PASS (header hiding and the `/auth` filter: HttpClientFactoryTest)
- T40-i again: the signed-in app's WebSocket is accepted under the stricter rule (server log: session started, none closed as not allowed). PASS

### Not tested
- Sign-out in the middle of a running sync, and the custom picture on instances on the creating device: unit tests only.
- Backup exclusion: flags checked in the merged manifest; no backup or phone transfer was run.
- QR join and live WebSocket push: see Pass 1. T40-a to T40-c and T40-e to T40-h: not repeated.

### Findings
- #68 Android background sync starts only after an app relaunch, not after pairing (older than T40)
- #69 ML Kit barcode scanner brings in Google usage reporting (older than T40; no traffic captured)

### Test data left behind
- Emulator app: multi mode, paired with family Workfam on a test server that is stopped. Its data was reset twice in this pass, which removed the Pass 1 leftovers.
