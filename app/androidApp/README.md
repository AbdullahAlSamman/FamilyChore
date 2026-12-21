# Android App Module (:app:androidApp)

## Purpose
The platform-specific entry point for the Android application. It handles Android-only lifecycle management and resources.

## Backup
- `allowBackup="false"`: nothing goes to Google's cloud (project rule: no external cloud). A single-device family therefore has no cloud copy.
- `res/xml/data_extraction_rules.xml`: Android 12+ still allows a direct phone-to-phone transfer. The `datastore` folder (server tokens, session) is excluded, so a new phone has to pair again; Room data and pictures may move. Android 11 and older transfer nothing.

## Dependencies
- `:app:shared`: Shared business and UI logic.
- **Android Gradle Plugin**: Application management.
- **Compose Multiplatform**: Root UI hosting.

## Consumers
- None (Final binary).

## Testing
- Android-specific UI tests and instrumentation tests.
