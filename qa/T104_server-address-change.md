---
ticket: T104
issue: 104
title: "[Tech] Find the server again when its address changes"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/104
branch: tech/T104_server-address-change
last_pass: 2026-12-23
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, ONB-02, AUTH-01, AUTH-02, CHORE-01, CHORE-02, REVIEW-01, NAV-03, CONN-01, CONN-04, CONN-05, T104-a]
findings: ["known limit: relaunch while another server has the address"]
---

## Pass 1 (2026-12-23): PASS WITH FINDINGS

- Device `Medium_Phone` API 37, debug build; modes single, multi. The app was rebuilt during the pass after each fix: smoke set and the first CONN-04 ran on `2a036a9`, the last CONN-05 and CONN-04 from a relaunch on `c6aa47e`, CONN-04 again, ONB-02 and T104-a on `c2b7f36` (final code)
- Gate: ticket ok, modes ok, permissions n/a (none touched), re-entry partial (relaunch only), smoke partial (single: ONB-01 only), l10n n/a (no new strings), logcat ok
- Pre-flight at `c2b7f36`: tests 1468, failures 0, errors 0, skipped 0 (JVM and iOS simulator: core, feature/auth, feature/dashboard, app/shared; Android host: feature/auth; server); assembleDebug ok; desktop compiles
- Test changes: new ServerFinderTest, DiscoveryBroadcasterTest, SqlServerInfoRepositoryTest; extended ServerHealthDataSourceTest, ConnectivityRepositoryImplTest, DataStoreTokenStorageTest, ChoreRepositoryImplTest, ServerDiscoveryViewModelTest, ApplicationTest

### Scenarios
- ONB-02, AUTH-01, AUTH-02, CHORE-01, CHORE-02, REVIEW-01 PASS, multi, the last five after the move to the new address (03-smoke.png); ONB-01 PASS, single
- NAV-03 PASS, multi
- CONN-01 PARTIAL, multi: banner and recovery seen; a blocked change was not tried
- CONN-04 PASS: with the old address gone the app was on the new one within 8 s, and a member added meanwhile showed without Refresh (01-down.png, 02-found.png). From a relaunch: banner on Select Profile, server found, sign-in works (07-cold.png, 08-cold-found.png). Again on the final code: new address after 7 s (10-down.png, 11-found.png)
- CONN-05 PASS on `c6aa47e`: banner stays, address kept, the other server got only 12 `GET /` in 40 s (04-foreign.png is from the first run). The app recovered when the right server was back (checked on `2a036a9`)
- T104-a PASS: Welcome open while another server answers at the address, then the right one takes over and the family is created there: nothing stored before pairing, id stored about 18 s after it, no banner (09-b-then-a.png)

### Fixed during the pass
- The live socket reconnected to the other server and so sent it the session token (4 times in 35 s). It now waits until the paired server has answered.
- That wait first asked for the server's health about every second; it now backs off to 30 s.
- An unpaired device learned the id of whatever server answered, so a family created on another server at that address would have stayed disconnected (found in review). It now learns the id only once paired.

### Not tested
- A real change of the computer's IP address: the old address was a TCP forwarder. Announcing again after a change is unit tested only.
- iOS and desktop search on a device: rewritten, compiled, not run.
- A physical phone on Wi-Fi: some phones or routers block mDNS.
- That single-device mode starts no search: unit tested only.

### Findings
- Known limit, not changed: a relaunch while another FamilyChore server has the old address sends that server the device token, gets a 401 and unpairs the device (05-relaunch-foreign.png). See "Finding the server again" in `core/README.md`.

### Test data left behind
- The debug build of this branch is installed for the emulator's owner profile; its app data was kept. The pass ran in a separate Android user, now removed, and scratch server folders; `server/data` was not touched.
