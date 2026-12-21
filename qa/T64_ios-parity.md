---
ticket: T64
issue: 64
title: "[Tech] iOS parity: build, Info.plist, locale, native camera/QR/mDNS"
url: https://github.com/AbdullahAlSamman/FamilyChore/issues/64
branch: tech/T64_ios-parity
platform: ios
last_pass: 2026-12-21
passes: 1
verdict: PASS WITH FINDINGS
modes: [single, multi]
scenarios: [ONB-01, AUTH-01, ONB-03, ONB-04, FAM-02, NAV-03, L10N-01, T64-a, T64-b, T64-c, T64-d]
findings: ["#65", "#66"]
---

## Pass 1 (2026-12-21): PASS WITH FINDINGS

- Commit `bab98b6` (uncommitted changes: yes, the T64 work); simulator iPhone 18 Pro (iOS 27.0), headless, Debug, `CODE_SIGNING_ALLOWED=NO`, driven with idb; modes single, multi (server `http://192.168.2.186:8080`)
- Gate: ticket ok (camera, QR and Bonjour on a device n/a), modes ok, permissions ok, re-entry partial (NAV-03 only), smoke partial (no CHORE-01, CHORE-02, REVIEW-01), l10n ok, logs ok (0 crash or exception)
- Pre-flight: iosSimulatorArm64Test core 184, feature/auth 33, feature/dashboard 96; jvmTest core 176, feature/auth 33, feature/dashboard 96; failures 0; assembleDebug ok; `xcodebuild` iosApp ok after adding the missing `import Shared` to `iOSApp.swift` (before: `cannot find 'KoinKt' in scope`). Kotlin/Native prebuilt re-downloaded (old cache was missing UIKit `linkdata`). Rebuilt and reinstalled during the pass after renaming the no-camera strings
- Test changes: new `core/src/iosTest`: IosAppLocaleApplierTest (2), CameraAccessTest (4), Ipv4FromSockaddrTest (4), NSDataExtTest (2); 18 `commonTest` names renamed (`,` and `()` are illegal on Kotlin/Native)
- Not unit testable: CameraCaptureView.ios, QrScannerView.ios, IosServerDiscovery delegates (AVFoundation/Bonjour need a device)

### Scenarios
- L10N-01 PASS: EN/AR switches strings and RTL in place, no relaunch (`ios-01-arabic.png`); QR screen in Arabic shows the new no-camera text (`ios-15-qr-ar.png`)
- T64-a PASS. Steps: manual connect `http://192.168.2.186:8080`. Expected: Welcome lists the server's families (cleartext HTTP allowed by ATS `NSAllowsLocalNetworking`)
- ONB-03 PASS on the simulator: dialog shows the `NSCameraUsageDescription` text; after grant the QR view shows `qr_error_no_camera` (no camera)
- ONB-04 PASS (iOS-expected): Don't Allow gives "Camera permission required"; Retry answers at once without a dialog, because iOS never asks twice (same dead end as #54)
- ONB-01, AUTH-01 PASS (single; family Iosqa, parent Dad, PIN 1234)
- FAM-02 PASS (iOS variant): picture dialog offers only Gallery and Preset (`hasCamera()` false); the system photo picker opens and the photo becomes the avatar (`ios-14-avatar.png`)
- NAV-03 PASS: relaunch opens Select Profile with Dad
- T64-b PASS. Steps: `plutil -p` the built Info.plist. Expected: camera and local-network texts, `NSBonjourServices` `_familychore._tcp`, ATS, `CFBundleLocalizations` en/ar, `en.lproj` + `ar.lproj`
- T64-c FIXED. Granted QR view said "QR scanner is not supported on iOS yet"; strings renamed to `camera_error_no_camera` / `qr_error_no_camera` (EN/AR)
- T64-d n/a (simulator). Bonjour discovery found nothing. The Mac's mDNSResponder (used by the simulator) does not see the same-host JmDNS service: Python zeroconf finds `192.168.2.186:8080`, `NSNetServiceBrowser` on the Mac does not, while it does find `_companion-link`. Needs a physical iPhone

### Not tested
- Live camera capture, QR scan, Bonjour discovery: physical iPhone needed
- CHORE-01, CHORE-02, REVIEW-01: not in this ticket's changed code

### Findings
- #65 [Bug] iOS shows a blank screen for 2-6s before the first frame
- #66 [Bug] Desktop app does not switch to RTL layout for Arabic

### Test data left behind
- Server dev data (`server/data`): none created (single-mode family Iosqa is local to the simulator app)
