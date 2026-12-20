# adb tips for FamilyChore emulator passes

Quirks met in real passes. Read before fighting the device.

## Emulator won't start from the CLI
`ERROR | AVD Pixel_10_Pro_XL is not compatible with this emulator. Last run QEMU version: 10, compatible QEMU version: 2`
The AVD was last booted by Android Studio Canary (newer emulator). Neither `sdk/emulator` nor `sdk/emulators/latest` can boot it. Ask the user to start it from Studio, then continue with `adb`.

## Typing text
- Gboard autocorrects and auto-capitalizes `adb shell input text`: "Mom" became "MO ". Use names Gboard leaves alone ("Mama", "Sami", "Camtest", "Dishes") and always read the field back (`ui.sh type` prints it).
- `input text` cannot type spaces directly; `ui.sh type` converts them to `%s`.
- Press `KEYCODE_BACK` to hide the keyboard before tapping buttons: the keyboard covers the lower half of the screen, and a tap there types a key instead of pressing the button (a "Create Family" tap deleted a letter).
- A trailing space in the dump (`'Mama '`) can be the composing region, not a real space. Hide the keyboard and dump again before deleting characters.

## Tapping
- `ui.sh tap` prefers exact text matches, but labels repeat (screen title "Family Overview" vs tab "Family", "Connect Manually" vs button "Connect"). When unsure, `ui.sh dump` and use `ui.sh tapxy` with the centre of the right bounds.
- Bottom tabs on the parent dashboard (1080x2400): Overview 100, Tasks 320, Behavior 540, Rewards 760, Family 980, all at y 2232. Child: Today 173, History 540, Store 906.
- Icon buttons have no text; match their content-desc (`Settings`, `Logout`, `Change Picture`, `Take Photo`, `Refresh`).

## Permissions
- `pm revoke` then one "Don't allow" can leave `USER_FIXED`; Android then denies without a dialog. Check with `ui.sh perm`, clear with `adb shell pm clear-permission-flags org.aals.family.chore android.permission.CAMERA user-fixed user-set`.
- When this happens in a test, it is also a product question: does the app tell the user to open Settings? Record it as a finding if not.
- `pm clear` resets permissions along with app data.

## Server
- Server must listen before connecting: wait for `Responding at http://0.0.0.0:8080` in its log.
- `adb reverse tcp:8080 tcp:8080`, then Connect Manually with `http://10.0.2.2:8080` (10.0.2.2 is the host from the emulator). mDNS discovery shows the host IP, which may not be reachable.
- Single Device mode has no server; anything that calls the network there (e.g. photo proof upload) fails with `NO_INTERNET` to `http://localhost`.

## Fast UI changes
An upload that takes ~80 ms finishes before a screenshot. Note such states (spinners) as "not observed" rather than claiming them.
