---
ticket: T96
issue: 96
title: "[Tech] Manual checks before the first release: iOS Release, desktop window, two devices, real camera"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/96
branch: tech/T96_pre-release-checks
last_pass: 2026-12-31
passes: 4
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-02, ONB-05, ONB-06, AUTH-01, CHORE-01, CHORE-02, CHORE-13, REVIEW-01, FAM-01, FAM-02, PROOF-01, PROOF-07, PROOF-08, L10N-01, T96-c, T96-d]
findings: ["proposed: No way to scan again after a used or expired invite", "proposed: small display findings", "proposed: A PIN saved from Arabic digits before T96 locks out a sole parent"]
---

## Pass 1 (2026-12-30): PASS WITH FINDINGS, real phone checks open

- Commit `b47ffd6` (uncommitted changes: no app code); desktop package on macOS, iPhone 18 Pro simulator (iOS 27.0) Release, emulator `Medium_Phone` debug; modes single, multi
- Gate: ticket partial (no real phone), modes ok, permissions partial (camera granted only), re-entry ok (relaunch), smoke ok, l10n ok, logs ok (0 FATAL on Android, no crash report on iOS)
- Pre-flight: tests 1749, failures 0 (core, feature/auth, feature/dashboard, app/shared, server); Gradle found most of them up to date for this code, so those results are from 28 and 29 December. assembleDebug and desktop createDistributable ok

### Real desktop window: PASS
Packaged app, own data folder, a visible window on macOS captured from the screen. Clicks, typing and sizes were sent from inside the app process, because the terminal has no macOS Accessibility permission.
- ONB-01, FAM-01, CHORE-01, AUTH-02 PASS, single
- T96-a Resize between 420x800, 300x600, 700x380, 1100x700 and maximized, also with Add Chore open. PASS: the layout follows, the typed name stays, the short window scrolls to Save Chore
- L10N-01 PASS: setup, Select Profile, all parent and child tabs in Arabic, mirrored; at 300 wide nothing is cut off on Tasks, Behavior and Family
- Not tested: dragging the window edge by hand

### iOS Release build: PASS on the simulator
iPhone 18 Pro simulator (iOS 27.0), `-configuration Release`, signed locally (ad hoc), driven with idb.
- T72-c PASS: the app name shows from the first frame; setup screen after about 2 s, first start and restart. An unsigned build shows a black screen instead: iOS refuses its launch screen (`Security error -67056`), so sign Release builds before judging the start
- ONB-01, FAM-01, CHORE-01, CHORE-02, REVIEW-01, AUTH-01, AUTH-02, NAV-03 PASS, single: Sami has 10 points after the approval; no crash report
- PROOF-01 partial, single: permission text and the message "No camera found on this device" are right; no photo possible on a simulator
- T96-b Find the server by itself: Server Discovery lists it on the simulator and on Android. PASS (T64-d could not show it on iOS)

### Two real app installs side by side: PASS
iOS Release on the simulator and the Android debug build on the emulator `Medium_Phone`, one server on an empty data folder. Neither app was refreshed; each change was on the other screen within about a second.
- iOS parent, Android child: new chore with preset picture, changed preset, uploaded photo, removed picture, approval (0 to 10 points, also in the open History), behavior points (25)
- Android parent, iOS child: -10 points in the open History and on Today (15)
- Android parent, iOS parent on Tasks: new chore with preset picture, changed preset, uploaded photo, removed picture
- Members: one added on iOS shows in Android's open Family tab, one added on Android in iOS's open Overview. Select Profile has no live connection: it shows a new member only when it opens again or the server comes back
- PROOF-01, PROOF-04 PASS, multi: photo from the emulator's camera, viewed and approved on iOS

### Used or expired invite on a screen: PASS
The invite QR from the iOS screen was the emulator's camera picture.
- ONB-05 PASS: joined as the invited child, twice (English and Arabic)
- T69-d PASS in English and Arabic, for a used code and for one that was never used and older than 10 minutes

### Multi-device fixes by hand on iOS: PASS
- CONN-01 PASS: banner, changes disabled, "Back online" by itself about 2 s after the server answers
- CONN-02 PASS (#45): saved members and the banner after an offline start; a member added meanwhile (in the test database) appears by itself 2 s after the server is back
- T76-a, CHORE-08 PASS (#76): picture changed while the server was frozen, server killed, app relaunched; shown at once, sent after the parent signed in again
- REVIEW-03 PASS (#75), see the two installs above
- #68 n/a: iOS has no background sync ("not yet supported on iOS" in the code)

### Not tested
- Real phone camera: scanning an invite and taking a photo proof. No phone was connected
- PROOF-01 on iOS, single and multi: the simulator has no camera
- A Release build on a physical iPhone: no signing team is set (`TEAM_ID` is empty)
- #80 (members request answered with an error) on iOS: unit tests only

### Findings
- proposed: PIN typed with Arabic digits is another PIN (high). `validatePin` uses `isDigit()`, which accepts `٥٦٧٨`, and the hash is taken of that text. Steps: iPhone with region Egypt, app in Arabic; the on-screen keys show `١٢٣٤`, and the right PIN 1234 is refused. A child PIN saved as `٥٦٧٨` got another hash than `5678`, so it fails on a device with Latin digits. With a US region the Arabic app shows Latin keys. Android not tried
- proposed: Photo proof opens the front camera and cannot switch (high). `CameraCaptureView` prefers it on Android and iOS, for proofs as for profile pictures. The core README names this for iOS, but it does not suit a photo of a chore. Seen on the emulator; iOS from the code
- proposed: Uploaded gallery photos keep their GPS location (high). A chore picture picked on iOS was stored on the server with its GPS data, and every device of the family downloads it
- proposed: No way to scan again after a used or expired invite (medium). The screen says to ask for a new QR code, but has only Refresh, which repeats the dead code. Android's system Back leads to Welcome, from where scanning works; the screen has no back button
- proposed: small ones (low): scan instructions touch the left screen edge; the QR has an empty `familyName`; the picture dialog stays open without a sign of progress while the server does not answer; the child's empty History has no text
- Known, seen again: #112 (the number keyboard also covers "Repeat your PIN"), #113

## Pass 2 (2026-12-30): PASS WITH FINDINGS, real phone checks open

- Commits `6eb352a`, `03fab26`, `1289330`, `ca3bedb` (fixes for the findings of pass 1); emulator `Medium_Phone` debug, iPhone 18 Pro simulator (iOS 27.0) Release with region Egypt; modes single (camera), multi. The Release build is from before the switch button got its dark disc; nothing else changed after it
- Gate: ticket partial (no real phone), modes ok, permissions partial (camera granted only), re-entry partial (sign out and in), smoke partial (no ONB-01, AUTH-02), l10n ok (invite text on iOS; the switch button has only a description), logs ok (0 FATAL on Android)
- Pre-flight: tests 970 on JVM and server, 736 in the iOS simulator (core, feature/auth, feature/dashboard), failures 0; assembleDebug and desktop compile ok. Each commit builds and passes the core tests by itself
- Test changes: new PhotoLocationTest, HashUtilsTest, CameraFacingTest; more in AuthValidatorTest, AuthRepositoryImplTest, ChoreImageRepositoryImplTest, ParentDashboardViewModelTest, PairingManagerTest, AuthRoutesTest
- Not unit testable: binding and switching the camera (platform views)

### Scenarios
- T96-c PIN in two scripts, iOS, multi. PASS: family PIN typed `١٢٣٤` and repeated `1234` is accepted; both sign in, `١٢٣٣` is refused; a child PIN typed `٥٦٧٨` on iOS opens with `5678` on Android. Points typed `١٥0` are 150
- PROOF-01, FAM-02 PASS, single, Android: proof opens the back camera, profile picture the front one, switching works both ways, the camera is released on close, the proof has no GPS data
- CHORE-13 PASS, iOS to server to Android: the photo that leaked in pass 1 and a rotated one (orientation 6) have no GPS data on the server; the rotated one is upright on both. Six sample photos (JPEG, HEIC) and a PNG with GPS data also come out clean and still open
- ONB-06 PASS: dialog closes after the join on Android and iOS, the second join is refused; after 10 minutes (12:35:21 to 12:45:21) a new code by itself, the old one refused, the new one works
- ONB-05 PASS: Android scanned the QR of the Arabic iOS app
- ONB-02, FAM-01, AUTH-01, CHORE-01, CHORE-02, REVIEW-01, L10N-01 PASS

### Not tested
- Real phones, as in pass 1. New for them: the camera switch on an iPhone (the simulator has no camera)
- Arabic digits typed on Android (adb cannot type them): same shared code, unit tests
- Uploading a gallery photo from Android: same shared code

### Findings
- Fixed: PIN in Arabic digits, front camera for proofs, GPS data in uploads. A PIN set with Arabic digits before has to be set again; pictures uploaded before keep their GPS data on the server until they are replaced
- Fixed on the parent's side: a used invite closes its QR, an expired one renews itself
- proposed: No way to scan again after a used or expired invite (medium, rarer now). The device that scanned the dead code still has only Refresh
- proposed: small ones from pass 1 (low), still open. New: the white close button of the camera cannot be seen on a bright scene

## Pass 3 (2026-12-30): PASS WITH FINDINGS, real phone checks open

- Commit `47a6387` plus uncommitted fixes for the five high findings of the code review; emulator `Medium_Phone` API 37, debug build; mode multi, server with an empty data folder
- Gate: ticket ok, modes partial (multi only: invites and uploads need a server), permissions n/a (no permission touched), re-entry partial (Home and back), smoke partial (ONB-02, FAM-01, CHORE-01 on the way), l10n n/a (no text changed), logcat ok (0 FATAL)
- Pre-flight: tests 1660, failures 0 (980 on JVM and server; 680 in the iOS simulator: core, feature/dashboard); assembleDebug ok
- Test changes: more in PhotoLocationTest, AuthRepositoryImplTest, ParentDashboardViewModelTest, PairingManagerTest

### Scenarios
- ONB-06 PASS, now 2 minutes: code of 15:22:28 replaced by itself at 15:24:29, the old one refused, the new one works. App in the background 15:24:34 to 15:26:42: no new code meanwhile, a new one 4 s after the return; the dialog closes after a join with it
- CHORE-13 PASS, Android gallery to server: a JPEG with GPS, XMP, IPTC city and street, and appended videos with `©xyz` and `loci` (written by ffmpeg). Android's picker had only emptied GPS and XMP; the file on the server has none of them, the same length, opens, and keeps orientation 6
- T96-d Server down with an open invite PASS: another program took over port 8080. In 55 s it got only health checks (`GET /`), no token and no pairing code; the QR stayed

### Not tested
- Real phones, as in pass 1. New for them: a real motion photo (Samsung, Pixel); the video part here was made with ffmpeg
- iOS and desktop: the pause of the invite check in the background (same shared code)
- XMP over 65 KB, XMP split over several segments, and GPS data with a tag of an editor: unit tests only. Android's picker empties GPS and XMP before the app gets the file

### Findings
- Fixed: invite code sent while the server is down, invite valid for 10 minutes and renewed in the background, an invite opening by itself after a failed reload, places in IPTC, long XMP, motion photo videos and GPS data with tags of editors
- An open invite on a visible screen still always shows a working code (decided: a new one every 2 minutes)
- Open from the review: a proof of a high-resolution camera can be over the 10 MB limit (medium); on Android, switching the camera right after the shutter loses the photo (medium); a PIN saved from Arabic digits before T96 locks out a sole parent (medium)
- proposed: No way to scan again after a used or expired invite (medium), more likely now that a code lives 2 minutes

### Test data left behind
- The app on `Medium_Phone` is signed in to the test family "Qateam"; its server data was temporary, so clear the app data before the next pass

## Pass 4 (2026-12-31): PASS WITH FINDINGS, real phone checks open

- Commit `47a6387` plus uncommitted fixes: the five high findings and the two camera findings of the code review; emulator `Medium_Phone` API 37, debug build; mode multi, server with an empty data folder, app connected through a proxy that can answer 413
- Gate: ticket ok, modes partial (multi only: the size limit is the server's), permissions partial (camera granted only), re-entry n/a (not touched), smoke partial (ONB-02, FAM-01, CHORE-01 on the way), l10n ok (new message in Arabic, RTL), logcat ok (0 FATAL)
- Pre-flight: tests 1646, failures 0 (core and feature/dashboard on JVM and iOS simulator, feature/auth on JVM, server); assembleDebug ok
- Test changes: ChildDashboardViewModelTest (too large), ChoreDataRoutesTest (40 MB over a real socket; it failed before the fix). The Android camera view is not unit testable

### Scenarios
- PROOF-08 PASS after a second fix. First try: shutter and switch 9 ms apart, before the button was redrawn as disabled, still lost the photo. With the check in the click: 3 of 3 member pictures and 1 proof kept. The recording shows the dimmed button
- PROOF-07 PASS: message in English and Arabic, the chore stays "To do". Direct uploads to the server: 12 and 40 MB get 413; before the fix 12 and 15 MB got 500, 20 and 40 MB no answer
- PROOF-01 PASS: back and front camera, stored at 1920x1440 (front), waiting for review
- Photo size: a camera whose largest size is 1856x1392 opens with that one
- FAM-02 partial: front camera and new avatar; no switch to the back camera and back. REVIEW-01 partial: the parent sees the proof and declines it, the child adds a new one

### Not tested
- Real phones: on every emulator camera the chosen size was also the largest one, so a smaller photo on a 12 to 200 MP camera is not proven yet: check the stored pixel size of one proof
- iOS: the camera code did not change; its photos keep their size, a too large one gets the new message (shared code)

### Findings
- Fixed: a proof over 10 MB, the photo lost by switching, the server's missing answer to a large upload (also for chore pictures)
- Open: a PIN saved from Arabic digits before T96 locks out a sole parent (medium)
- proposed: No way to scan again after a used or expired invite (medium)
- proposed: A chore picture picked offline and refused later as too large disappears without a message (low); only refused presets are reported

### Test data left behind
- None: the app data on `Medium_Phone` was cleared
