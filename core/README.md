# Core Module (:core)

## Purpose
The `:core` module provides shared infrastructure, domain models, and utilities used by both the server and all client applications. It is the central foundation of the FamilyChore project.

## Key Components
- **Domain Utilities**: `Result` wrapper for idiomatic error handling and `DataError` definitions.
- **Presentation Utilities**: `UiText` for multiplatform-safe string resource handling and `ValidationMappers` for error localization.
- **Localization**: Single Source of Truth (SSOT) for all application strings via `composeResources`. Supports English and Arabic (RTL).
- **Data Utilities**: `HttpClientFactory` for Ktor client configuration and `SafeCall` helpers for consistent network error mapping.
- **Local Persistence**: `FamilyDatabase` (Room KMP) definition and entities (`UserEntity`, `ChoreEntity`, `TransactionEntity`) with multi-tenant scoping.
- **Domain Models**: Core models like `User`, `Family`, `Transaction`, `Reward`, and `PairingToken` used across the project.

## Dependencies
- **Kotlin Multiplatform**: Core platform.
- **Room KMP**: Local database with KSP code generation.
- **Ktor Client**: Core networking.
- **Compose Multiplatform**: For `UiText` resource resolution.
- **Koin**: Dependency injection core.
- **KotlinX Serialization**: JSON serialization.

## Consumers
- `:server`: Uses domain models, Result wrapper, and shared data entities.
- `:app:shared`: Main consumer for UI logic and local database access.
- `:feature:auth`: Uses domain models and presentation utilities for onboarding.
- All future feature modules.

## Testing
- Unit tests are located in `src/commonTest`.
- `ResultTest`: Tests functional operators.
- `SafeCallTest`: Tests Ktor response mapping using `MockEngine`.
- `UiTextTest`: Basic validation of string wrappers.

## Networking notes
- `HttpClientFactory` resolves relative URLs against `BaseUrlProvider` in a suspend `HttpSend` interceptor (no `runBlocking`).
- No token refresh: the server currently issues non-expiring placeholder tokens (`dummy-jwt-<id>`). Add `refreshTokens` to the `Auth` plugin when real expiring JWTs land.
- `camera_error_unsupported_*` / `qr_error_unsupported_*` strings back the iOS/desktop fallback views for `CameraCaptureView` and `QrScannerView`.

## Preferences, session and locale
- `AppPreferencesRepository` (language, offline mode, server URL/name) and `SessionRepository` (token, family, user, clear) wrap `TokenStorage`. Presentation (ViewModels, `App.kt`) must use these, never `TokenStorage` directly.
- `AppLocaleApplier` (domain) applies the selected language per platform via `platformModule`: Android updates default locale + application resources, JVM sets the default locale.
- TODO (iOS): `IosAppLocaleApplier` is a no-op until NSLocale/AppleLanguages handling is implemented and verified on a Mac.
- Android `CameraCaptureView` gets its `Context` from the `AndroidView` factory (not `LocalContext`) and uses a main-looper executor. Not verified on a device in this change.
- `BackgroundSyncScheduler` (domain) is implemented by `ChoreBackgroundSyncScheduler`, which delegates to the per-platform `ChoreSyncScheduler`; ViewModels depend only on the interface.
- `PairingToken.role` (nullable) is set by the invite generator when the invite targets a specific member; generic invites leave it null.
