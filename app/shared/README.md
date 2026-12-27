# Shared App Module (:app:shared)

## Purpose
The `:app:shared` module acts as the "orchestration layer" for all client applications (Android, iOS, Desktop, Web). it contains shared UI components, ViewModels, and state management logic.

## Key Responsibilities
- **Navigation**: Implements the main navigation graph using Type-Safe Compose Navigation.
- **Shared UI**: Contains common screens (e.g., Onboarding, Dashboard) shared across all platforms.
- **Entry Points**: Provides the entry point for platform-specific modules.

## Dependencies
- `:core`: Infrastructure foundation.
- **Compose Multiplatform**: Shared UI.
- **Koin**: DI for ViewModels and repositories.
- **SKIE**: Enhanced Swift interop for iOS targets.

## Consumers
- `:app:androidApp`
- `:app:desktopApp`
- `iosApp` (Xcode project)

## Multi-Language Support
The app supports English and Arabic with full RTL support. 
- **Localization**: All strings are stored in `:core` and accessed via `stringResource(Res.string.key)`.
- **Locale Management**: `MainViewModel` observes the language preference from `TokenStorage` and updates the `MainState`.
- **RTL Handling**: `App.kt` wraps the content in the platform `LanguageProvider` and `key(language)`, so Compose resources reload on a language change. `LanguageProvider` provides `LocalLayoutDirection` on every platform (iOS since T64, desktop since #66); the platform locale itself is set by `AppLocaleApplier` from `MainViewModel`.
- **iOS entry**: `iosApp/iOSApp.swift` (`import Shared`, `KoinKt.doInitKoin`) and `ContentView.swift` (`MainViewControllerKt.MainViewController(onFirstFrame:)`). Build: `xcodebuild -project app/iosApp/iosApp.xcodeproj -scheme iosApp -destination 'platform=iOS Simulator,name=<device>' CODE_SIGNING_ALLOWED=NO build`.
- **Arabic Support**: Mandatory Arabic translations are provided in `values-ar/strings.xml`.

## Testing
- Tests are located in `src/commonTest`.
- (Planned) ViewModel unit tests and Compose UI tests.

## Smart Start
`App.kt` picks the start destination from `TokenStorage`: authenticated user goes to Dashboard, remembered server goes to Welcome/User Selection, fresh install goes to Server Discovery. Language change re-keys the `NavHost` (`key(language)`) so all screens reload strings and layout direction.

`MainState.Loading` shows `LoadingScreen` (app name and spinner) until the start destination is known (#65). On iOS `LaunchScreen.storyboard` has the same look and covers the time before that: `ContentView.swift` keeps it behind Compose until `MainViewController(onFirstFrame)` reports the first frame. Change both together. It has no translated text, because the saved language is not loaded yet.

## Language handling
- `MainViewModel` applies the language through `AppLocaleApplier` (core) on startup and on every change; `LanguageProvider` (Android) only provides layout direction and a locale-adjusted `Configuration` and has no side effects in composition.
- Old installs (T40): a paired install (offline mode not on) with a token or family but no device credential predates real tokens, so the server refuses it. `MainViewModel` then calls `AuthRepository.leaveFamily()`, cancels background sync and starts like a fresh paired install (health check, then `WelcomeRoute(pairingLost = true)`) to join by QR again.
- Lost pairing: `MainViewModel.onPairingLost()` (from the auth graph when the server refuses the device credential) calls `AuthRepository.leaveFamily()`, cancels background sync and emits `MainEvent.NavigateToWelcome(pairingLost = true)`.
- Logout is handled by `MainViewModel.onLogout(familyId)`, which signs out (`AuthRepository.signOut()`, revoking the session on the server) and emits `MainEvent` (`NavigateToUserSelection` / `NavigateToAuth`); `App.kt` only navigates. With `signInAgain = true` (T95: the server is back but refused the sign-in from saved data) user selection says why. Background sync is scheduled through the domain `BackgroundSyncScheduler`: at app start for a paired device and in `onOnboardingComplete()` after creating, joining or signing in to a family (#68), never in single-device mode. A full logout (no family kept, `clear()`) also cancels it, so the old family's chores stop syncing into Room; logging out to user selection keeps it running for the same family.
