# Auth Feature Module (:feature:auth)

## Purpose
This module handles the onboarding and authentication flow for the FamilyChore application. It includes pairing with a local server via QR code, profile selection, and PIN-based authentication.

## Key Screens
- **WelcomeScreen**: Entry point for setting up or joining a family. In multi-device mode a device joins only by an invite QR code (T40): no family list (`FamiliesState.NotListed`, no `getFamilies` call) and `OnFamilyClick` is ignored. Single-device mode lists the Room families and does not offer "Join Existing Family" (`WelcomeState.Content.canJoinFamily`, T46); the back arrow leads to the mode choice. `WelcomeRoute(pairingLost = true)` shows `auth_pairing_lost` (EN/AR) above the actions.
- **CreateFamilyScreen**: Allows parents to initialize a new family hub and parent profile. Since T40 the form also takes the founder's PIN and its repeat (`AuthValidator.validatePin` + `validatePinConfirmation`, `auth_pin_mismatch_error`; checked on submit, cleared while typing, max 8 digits). `AuthRepository.createFamily(name, nickname, pin)` sends the hash with the family and signs the founder in, so `FamilyCreated` goes straight to the parent dashboard. There is no separate PIN setup step any more: a founder who quit before setting a PIN used to be locked out, because only a parent may set a parent's PIN.
- **QrScannerScreen**: Handles scanning the pairing QR code from a parent device. It stores only the server URL and opens `UserSelectionRoute(pairingToken, invitedUserId)`; the pairing code is never stored as a token.
- **UserSelectionScreen**: Fetches and displays available profiles in a paired family.
  - Pairing mode (from a QR): lists `/auth/pair/users`; an invite made for one member (`invitedUserId`) confirms that member at once. `/auth/pair/confirm` stores the device credential. A 400 there means the invite expired, was used or does not fit: `auth_invite_invalid` (EN/AR), not the PIN message `toUiText()` gives for a 400.
  - Family mode: first calls `signOut()` (picking a profile means no one is signed in; this also revokes a leftover session on the server), then loads the members with the device credential. A 401 there means the server refused the device itself: `UserSelectionEvent.PairingLost` goes up through `authGraph(onPairingLost)` to `MainViewModel.onPairingLost()` (unpair, cancel background sync, Welcome with the notice).
  - A child without a PIN is signed in with `selectUser` (a server session in paired mode), shared with PinEntry as `signInWithoutPin` (`PinlessSignIn`). A 403 (a PIN was set since) opens the PIN screen; other failures show the error on the list.
  - Badges: a child's number counts the open chores of their Today tab (`FilterChoresForUserUseCase` from `core`, so no recurring templates or tomorrow's instances, #82), a parent's the chores waiting for approval. In single-device mode the list runs `ChoreGenerationUseCase` first, so today's instances exist before a dashboard was opened.
- **PinEntryScreen**: Verifies an existing user's PIN (setup mode was removed in T40; first PINs come with family creation or from a parent). A child without a PIN is signed in via `signInWithoutPin` instead; a 403 shows the PIN field. After 5 wrong PINs the server locks the user for 5 minutes (429), shown as `error_too_many_attempts`. `PinEntryViewModel` declares `userRole` before its `init` block (initializers run in source order), so the role loaded at init is reused on verify without a second `getUser` call. Leaving the screen before the dashboard opens cancels the sign-in (`launchSignIn`): the ViewModel outlives the back animation, long enough to finish it. The repository undoes an unfinished sign-in; one that had just finished is signed out by the ViewModel. Neither touches a member who signed in meanwhile. System back does the same through `NavigationBackHandler` while a sign-in runs.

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
- **CameraX & ZXing core (Android)**: Camera preview and QR code reading, on the device only.

## Implementation Details
- **Connectivity banner**: Welcome and User Selection use the shared `core` `ConnectivityBanner` (title only) while the paired server is unreachable in multi-device mode.
- **Saved members while disconnected**: User Selection lists the members saved in Room when the server cannot be reached (`AuthRepositoryImpl.getFamilyMembers` fallback, see `core` README). Saved `requiresPin` may be stale, so while the server is down every pick goes to the PIN screen (fail closed, `canTrustListedPinSetting`); the PIN is then checked against what this device saved (T95, below). A child without a PIN skips the PIN screen only in single-device mode or with the server reachable. A cold start into the dashboard still works offline because `getCurrentUser` falls back to the saved user.
- **Reload when the server returns (#45)**: User Selection in family mode reloads the members by itself when the server becomes reachable. A list on screen stays there while loading and if loading fails. Every load waits for the sign-out above, as a session that is still ending could answer 401, which reads as a lost pairing.
- **Sign-in while the server is down (T95)**: `verifyPin` and `selectUser` fall back to the sign-ins saved on this device (`core` README, "View-only sign-in"). The PIN screen shows `error_sign_in_needs_server` for a member who never signed in here and `error_too_many_attempts` after 5 wrong PINs. `UserSelectionRoute(signInAgain = true)` shows `auth_sign_in_again` over reloads until a profile is picked: the server is back but refused the saved sign-in.
- **Localization**: All user-facing strings are strictly localized (English/Arabic). ViewModels use `UiText` to handle dynamic errors and messages consistently.
- **QrScannerView**: A platform-specific Composable implemented via `expect`/`actual`.
    - **Android**: CameraX preview and frames (about 1280x960), read by `QrDecoder` (ZXing core) from the brightness plane. It replaced Google ML Kit (T69), which brought Google's usage reporting (`datatransport`) into the app; do not add ML Kit or Play Services back. The preview uses `ImplementationMode.COMPATIBLE`, because the default surface cannot be clipped to its square.
    - **iOS**: AVFoundation back camera + `AVCaptureMetadataOutput` (QR only), results on the main queue; the session runs via `:core` `CameraSessionRunner`. Without a camera (simulator) it shows `qr_error_no_camera` (EN/AR) and the user connects by manual URL. Not verified on a physical iPhone yet.
    - **JVM**: Unsupported-platform fallback showing a localized (EN/AR) message. TODO: no desktop camera pipeline exists yet.
    - Permission state stays in the ViewModel.
- **Permission Handling**: `rememberCameraPermissionManager` (`:core`, expect/actual) requests the camera permission from a `LaunchedEffect` in `QrScannerRoot` keyed on `QrScannerState.NoPermission.permissionRequestCount`. The ViewModel starts at 1, so the screen asks on entry (Android answers `true` at once, without a dialog, when the permission is already granted). A denial resets it to 0, so the screen never asks again by itself; the retry button sets it back to 1. Retry taps while a request is open (count > 0) are ignored, because Android refuses a second launch with a denial that would drop the user's real grant. A grant moves to `Scanning`.

## Testing
- **ViewModel Unit Tests**: Comprehensive coverage for all onboarding flows, including QR parsing, permission state updates, and navigation events, using JUnit5, Turbine, and AssertK.
- **`QrDecoderTest`** (`androidHostTest`, `:feature:auth:testAndroidHostTest`): invite with an Arabic family name, padded camera rows, turned, dim and noisy frames, frames without a code. The task also runs the common tests against the Android build.

## Server Discovery
- **ServerDiscoveryScreen/ViewModel**: scans LAN via `ServerDiscovery`, lists `DiscoveredServer` (name + url), saves selection to `TokenStorage`. "Scan again" cancels the running search first; searches are independent of each other, so the background search for a moved server (`core` README, T104) does not disturb this screen. Manual URL entry validated by `DiscoveryValidator`. The name is null after connecting by address or when the announcement has none: Welcome then shows its general title and the list "Unnamed server" (`discovery_server_unnamed`, EN/AR). Welcome ignores a saved name in single-device mode (T46).
- **Platforms**: Android NSD, JVM JmDNS, iOS `NSNetServiceBrowser` (`:core` `IosServerDiscovery`: main run loop, strong references to browser/delegates/services, first IPv4 of the resolved addresses via `ipv4FromSockaddr`; iOS asks for local-network access on first use). iOS discovery is not verified on a physical iPhone yet. It cannot be checked on the simulator with the server on the same Mac: the simulator uses the Mac's mDNSResponder, which does not see the server's JmDNS announcements from its own address (Python zeroconf sees them, `NSNetServiceBrowser` on the Mac does not).
- **Smart Start** (in `:app:shared` `MainViewModel`): a stored family goes to User Selection (paired mode also needs the device credential, otherwise the device re-pairs); serverUrl only goes to Welcome; otherwise Discovery.

## State shape
- `WelcomeState`, `CreateFamilyState`, `ServerDiscoveryState` are sealed interfaces with a `Content` data class; each screen is a single phase (loading/error are fields so typed input and connectivity UI never disappear). Roots `when`-match the state and pass `Content` to the pure Screen.
- ViewModels use `AppPreferencesRepository` / `SessionRepository` instead of `TokenStorage`.
- `QrScannerView.android.kt` gets its `Context` from the `AndroidView` factory (no `LocalContext`).
- Auth completion carries the user role: `PinEntryEvent.PinVerified(role)`, `UserSelectionEvent.PinVerified(role)`, and the confirmed user's role after a QR join. `authGraph(onOnboardingComplete: (UserRole?) -> Unit, onPairingLost: () -> Unit)`.
