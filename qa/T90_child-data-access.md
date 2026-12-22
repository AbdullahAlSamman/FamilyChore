---
ticket: T90
issue: 90
title: "[Bug] A child can read siblings' points and proof photos; iOS discovery in the domain layer imports data"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/90
branch: bug/T90_child-data-access
last_pass: 2026-12-22
passes: 1
verdict: PASS
modes: [multi]
scenarios: [ONB-02, AUTH-02, FAM-01, T90-a]
findings: []
---

## Pass 1 (2026-12-22): PASS

- Commit `5ead202` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi
- Gate: ticket partial (points on the device, proofs by route tests only), modes ok (multi only: single-device mode has no server), permissions n/a, re-entry n/a, smoke partial (ONB-02, AUTH-02, FAM-01 only), l10n n/a (no string change), logcat ok (0 FATAL)
- Pre-flight: JVM tests of core, feature/auth, feature/dashboard and server ok; iOS simulator tests of core ok (covers the moved `NSData` helper); assembleDebug ok
- Test changes: DataRoutesAccessTest, TransactionRepositoryImplTest, FamilyDatabaseTest; NSDataExtTest moved with its helper

### Scenarios
- ONB-02, FAM-01, AUTH-02 PASS
- T90-a Parent gives Sami 10 points and signs out; an entry for the sibling is added on the server; Sami signs in. PASS: 10 points and one History entry; the sibling's entry is not in the device's database

### Not tested
- A child opening their own earlier proofs, and a parent opening a child's: route tests only
- The iOS app by hand
