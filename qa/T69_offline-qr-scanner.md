---
ticket: T69
issue: 69
title: "[Tech] ML Kit barcode scanner brings in Google usage reporting (datatransport)"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/69
branch: tech/T69_offline-qr-scanner
last_pass: 2026-12-22
passes: 2
verdict: PASS
modes: [multi]
scenarios: [ONB-02, ONB-03, ONB-04, ONB-05, FAM-01, T69-a, T69-b, T69-c, T69-d]
findings: []
---

## Pass 1 (2026-12-22): PASS

- Commit `5ead202` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi. For ONB-05 the emulator ran with the invite code as its camera picture
- Gate: ticket ok, modes ok (multi only: single-device mode has no QR join), permissions ok, re-entry ok (scanner opened twice, relaunch), smoke partial (ONB-02, FAM-01 only), l10n ok (no string change, scanner checked in Arabic), logcat ok (0 FATAL)
- Pre-flight: JVM tests 589, failures 0 (core 279, feature/auth 47, feature/dashboard 115, app/shared 14, server 134); feature/auth Android host tests 52 and iOS simulator tests 47, failures 0; assembleDebug and desktop compile ok
- Test changes: QrDecoderTest (5, new, `:feature:auth:testAndroidHostTest`)

### Scenarios
- ONB-02, ONB-03, ONB-04, FAM-01 PASS
- ONB-05 PASS: the invite from the parent's dialog signs the child in; relaunch shows Select Profile. A code that is no invite shows the error in Arabic and scanning goes on
- T69-a No Google libraries in the app. PASS: no `mlkit`, `datatransport`, `firebase` or `play-services` in the debug and release dependencies; none of their classes in the debug APK (3263 before) and none of their entries in its manifest. Permissions unchanged; debug APK 57.7 MB before, 34.9 MB now
- T69-b Smaller, tilted (25 degrees) and blurred codes. PASS: the app left the scanner for each; the next screen was looked at only for the blurred one. In a 1280x960 picture the new build also reads the code at about 160 and 120 pixels wide, where the ML Kit build read neither

### Not tested
- A real phone camera
- Network traffic was not captured, before or after
- The `datatransport` job from the issue did not show up with the old build either, so its absence now proves nothing; T69-a is the evidence

### Findings
- Fixed in pass 2: Scanning a used invite code shows "PIN must be between 4 and 8 digits" (older than T69)
- Fixed in pass 2: The camera preview on the scan screen is taller than its box and covers part of the instruction text (older than T69)

## Pass 2 (2026-12-22): PASS

The two findings of pass 1 are fixed.

- Commit `5ead202` (uncommitted changes: yes); device `Medium_Phone` API 37, debug build; modes multi
- Gate: ticket partial (used invite by unit tests only), modes ok (multi only), permissions n/a, re-entry ok (scanner opened twice), smoke n/a (scan screen and join messages only), l10n ok (new string EN and AR, not seen on a screen), logcat ok (0 FATAL)
- Pre-flight: JVM tests 592, failures 0 (core 279, feature/auth 50, feature/dashboard 115, app/shared 14, server 134); feature/auth Android host tests 55 and iOS simulator tests 50, failures 0; assembleDebug and desktop compile ok
- Test changes: UserSelectionViewModelTest (3 new)

### Scenarios
- T69-c The camera preview stays inside its square and the text below is free. PASS in English and Arabic
- T69-d A used or expired invite says so instead of naming the PIN. Unit tests only; the server does answer 400 to an unknown code, which the message is for

### Not tested
- T69-d on a screen, and ONB-05 again with the new preview: the emulator could not be started with a code as its camera picture. The part that reads the code did not change since pass 1
