# Desktop App Module (:app:desktopApp)

## Purpose
The platform-specific entry point for the Desktop (JVM) application. It handles window management and Desktop-specific assets.

## Build flags
- `run` / `hotRun` (every `JavaExec` task) set `-Dfamilychore.debug=true`, which `:core` reads into `AppBuildInfo.isDebug` to enable HTTP body logging. Packaged distributions don't set it, so they log without bodies.

## Dependencies
- `:app:shared`: Shared business and UI logic.
- **Compose Multiplatform (Desktop)**: UI rendering for JVM.

## Consumers
- None (Final binary).

## Testing
- Desktop-specific JVM tests.
