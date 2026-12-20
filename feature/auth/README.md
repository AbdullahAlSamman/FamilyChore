# Auth Feature Module (:feature:auth)

## Purpose
This module handles the onboarding and authentication flow for the FamilyChore application. It includes pairing with a local server via QR code, profile selection, and PIN-based authentication.

## Key Screens
- **WelcomeScreen**: Entry point for setting up or joining a family.
- **CreateFamilyScreen**: Allows parents to initialize a new family hub and parent profile.
- **QrScannerScreen**: Handles scanning the pairing QR code from a parent device.
- **UserSelectionScreen**: Fetches and displays available profiles in a paired family.
- **PinEntryScreen**: Handles PIN setup (for new users) and verification (for existing users). `PinEntryViewModel` declares `userRole` before its `init` block (initializers run in source order), so the role loaded at init is reused on verify without a second `getUser` call.

## Architecture
Follows the project's strict MVI pattern:
- **Root/Screen Split**: Logic (DI, Events) in Root, UI (State, Actions) in Screen.
- **ViewModel**: Uses `State`, `Action`, and `Event` pattern.
- **Type-Safe States**: Complex screens (PIN Entry, QR Scanning, User Selection) use `sealed interface` for states to ensure compile-time safety and prevent illegal UI states (e.g., showing a user list while loading).
- **Navigation**: Uses Type-Safe Compose Navigation with local routes.

## Dependencies
- `:core`: Shared infrastructure and domain models.
- **Koin**: Dependency injection.
- **Navigation Compose**: Shared navigation logic.
- **Lifecycle Compose**: State observation.
- **CameraX & ML Kit (Android)**: Real-time QR code scanning infrastructure.

## Implementation Details
- **Connectivity banner**: Welcome and User Selection use the shared `core` `ConnectivityBanner` (title only) while the paired server is unreachable in multi-device mode.
- **Saved members while disconnected**: User Selection lists the members saved in Room when the server cannot be reached (`AuthRepositoryImpl.getFamilyMembers` fallback, see `core` README). Saved `requiresPin` may be stale, so while the server is down every pick goes to the PIN screen (fail closed, `canTrustListedPinSetting`); a PIN check needs the server and shows its normal error. A child without a PIN skips the PIN screen only in single-device mode or with the server reachable. A cold start into the dashboard still works offline because `getCurrentUser` falls back to the saved user.
- **Localization**: All user-facing strings are strictly localized (English/Arabic). ViewModels use `UiText` to handle dynamic errors and messages consistently.
- **QrScannerView**: A platform-specific Composable implemented via `expect`/`actual`.
    - **Android**: Uses CameraX for preview and Google ML Kit Barcode Scanning for detection.
    - **JVM/iOS**: Unsupported-platform fallback showing a localized (EN/AR) message. TODO: real scanner; no iOS/desktop camera pipeline exists yet.
    - `androidMain` view reads `LocalContext` to bind CameraX (documented exception in root `CLAUDE.md`); permission state stays in the ViewModel.
- **Permission Handling**: `rememberCameraPermissionManager` (`:core`, expect/actual) requests the camera permission from a `LaunchedEffect` in `QrScannerRoot` keyed on `QrScannerState.NoPermission.permissionRequestCount`. The ViewModel starts at 1, so the screen asks on entry (Android answers `true` at once, without a dialog, when the permission is already granted). A denial resets it to 0, so the screen never asks again by itself; the retry button sets it back to 1. Retry taps while a request is open (count > 0) are ignored, because Android refuses a second launch with a denial that would drop the user's real grant. A grant moves to `Scanning`.

## Testing
- **ViewModel Unit Tests**: Comprehensive coverage for all onboarding flows, including QR parsing, permission state updates, and navigation events, using JUnit5, Turbine, and AssertK.

## Server Discovery
- **ServerDiscoveryScreen/ViewModel**: scans LAN via `ServerDiscovery`, lists `DiscoveredServer` (name + url), saves selection to `TokenStorage`. Manual URL entry validated by `DiscoveryValidator`.
- **Platforms**: Android NSD, JVM JmDNS, iOS stub (not implemented).
- **Smart Start** (in `:app:shared` `App.kt`): token + familyId + serverUrl goes to Dashboard; serverUrl only goes to Welcome; otherwise Discovery.

## State shape
- `WelcomeState`, `CreateFamilyState`, `ServerDiscoveryState` are sealed interfaces with a `Content` data class; each screen is a single phase (loading/error are fields so typed input and connectivity UI never disappear). Roots `when`-match the state and pass `Content` to the pure Screen.
- ViewModels use `AppPreferencesRepository` / `SessionRepository` instead of `TokenStorage`.
- `QrScannerView.android.kt` gets its `Context` from the `AndroidView` factory (no `LocalContext`). Not verified on a device in this change.
- Auth completion carries the user role: `PinEntryEvent.PinVerified(role)`, `UserSelectionEvent.PinVerified(role)`, `QrScannerEvent.QrCodeDetected(..., role)` (from `PairingToken.role`, null for generic invites). `authGraph(onOnboardingComplete: (UserRole?) -> Unit)`.
