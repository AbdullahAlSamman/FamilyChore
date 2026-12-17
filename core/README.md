# Core Module (:core)

## Purpose
The `:core` module provides shared infrastructure, domain models, and utilities used by both the server and all client applications. It is the central foundation of the FamilyChore project.

## Key Components
- **Domain Utilities**: `Result` wrapper for idiomatic error handling and `DataError` definitions.
- **Presentation Utilities**: `UiText` for multiplatform-safe string resource handling and `ValidationMappers` for error localization.
- **Localization**: Single Source of Truth (SSOT) for all application strings via `composeResources`. Supports English and Arabic (RTL).
- **Data Utilities**: `HttpClientFactory` for Ktor client configuration and `SafeCall` helpers for consistent network error mapping.
- **Local Persistence**: `FamilyDatabase` (Room KMP) definition and entities (`UserEntity`, `ChoreEntity`, `TransactionEntity`) with multi-tenant scoping. `ChoreEntity.proofs` holds the photo-proof history (JSON list of `ChoreProofDto`, mapped in `data/mapper/ChoreProofMappers.kt`). Pre-release policy: the schema stays at version 1 (`schemas/.../1.json`) and is edited in place without migrations. After a schema change, purge local data (Android: clear app data or reinstall; desktop: delete `~/.familychore/familychore.db`), otherwise Room fails its integrity check at startup. TODO before the first release: bump the version and add real migrations so the Transaction ledger is never wiped.
- **Photo proof history**: `Chore.proofs: List<ChoreProof>` (`fileId`, `uploadedAt`, `ProofOutcome` SUBMITTED/APPROVED/DECLINED/REJECTED) synced from the server; `Chore.proofSubmissions()` returns them newest first and treats a legacy `proofFileId` as one submission.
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
- Bearer token: `sessionBearerAuth` (in `HttpClientFactory`) reads the token from `TokenStorage` on every request. Ktor's `Auth` bearer provider was removed because it cached the first token and kept sending the previous user's token after logout or re-pairing. No refresh: the server issues non-expiring placeholder tokens (`dummy-jwt-<id>`); revisit when real expiring tokens land (#40).
- HTTP logging: bodies (PIN hashes, pairing tokens, photos) are logged only in debug builds (`LogLevel.ALL`), release uses `LogLevel.INFO`; the `Authorization` header is always sanitized. Debug comes from `AppBuildInfo` (domain `config`), bound per platform in `platformModule`: Android `FLAG_DEBUGGABLE`, JVM system property `familychore.debug` (set by the desktop `run`/`hotRun` tasks), iOS `Platform.isDebugBinary`.
- `camera_error_unsupported_*` / `qr_error_unsupported_*` strings back the iOS/desktop fallback views for `CameraCaptureView` and `QrScannerView`.

## Preferences, session and locale
- `AppPreferencesRepository` (language, offline mode, server URL/name) and `SessionRepository` (token, family, user, clear) wrap `TokenStorage`. Presentation (ViewModels, `App.kt`) must use these, never `TokenStorage` directly.
- `AppLocaleApplier` (domain) applies the selected language per platform via `platformModule`: Android updates default locale + application resources, JVM sets the default locale. Android also re-applies the last language from a `ComponentCallbacks` on every configuration change (the activity handles rotation/locale itself, so the system would otherwise reset `Locale.getDefault()` and app resources to the device language). Compose layout direction is driven separately by the chosen language.
- TODO (iOS): `IosAppLocaleApplier` is a no-op until NSLocale/AppleLanguages handling is implemented and verified on a Mac.
- Android `CameraCaptureView` gets its `Context` from the `AndroidView` factory (not `LocalContext`) and uses a main-looper executor. Not verified on a device in this change.
- `BackgroundSyncScheduler` (domain) is implemented by `ChoreBackgroundSyncScheduler`, which delegates to the per-platform `ChoreSyncScheduler`; ViewModels depend only on the interface.
- `PairingToken.role` (nullable) is set by the invite generator when the invite targets a specific member; generic invites leave it null.
