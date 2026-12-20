# Core Module (:core)

## Purpose
The `:core` module provides shared infrastructure, domain models, and utilities used by both the server and all client applications. It is the central foundation of the FamilyChore project.

## Key Components
- **Domain Utilities**: `Result` wrapper for idiomatic error handling and `DataError` definitions.
- **Presentation Utilities**: `UiText` for multiplatform-safe string resource handling and `ValidationMappers` for error localization.
- **Localization**: Single Source of Truth (SSOT) for all application strings via `composeResources`. Supports English and Arabic (RTL).
- **Data Utilities**: `HttpClientFactory` for Ktor client configuration and `SafeCall` helpers for consistent network error mapping. `responseToResult` maps 404 to `DataError.Network.NOT_FOUND`, so `ChoreRepositoryImpl.updateChoreStatus` undoes its optimistic Room write when the server refuses it (400/403/404/409). Exception: the system's own auto-reject (`SYSTEM_ACTOR_ID`, from `ChoreGenerationUseCase`) of a chore the server never had (404) keeps REJECTED, because the chore exists only on this device and undoing it would resend the request on every dashboard load. Ambiguous failures (5xx, `UNKNOWN`, no connection) keep the local write, because the server may already have applied it.
- **Ids (T43)**: new chore and transaction ids are `randomUUID()` (36 characters). `IdValidator` (`core:domain/validation`, `MAX_LENGTH = 50`, the server `varchar(50)` id columns) is the shared rule; the server rejects longer ids with 400. Recurring instances keep the deterministic `${templateId}_${startOfDayMillis}` (exactly 50 for a UUID template) so every device generates the same id and the server's idempotent create removes duplicates. Chores created before T43 with a 56-character id never reached the server; clear app data to drop them (no migration, dev data).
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
- `SafeCallTest`: Tests Ktor response mapping using `MockEngine` (incl. 404 to `NOT_FOUND`).
- `IdValidatorTest`: UUID, 50/51 characters, old concatenated format, blank.
- `ChoreGenerationUseCaseTest`: recurring instance ids of a UUID template fit 50 characters and are the same on every device.
- `UiTextTest`: Basic validation of string wrappers.
- `ChoreRepositoryImplTest`: WebSocket reconnect loop (drop, clean close, backoff on virtual time, early reconnect when reachable, silent dead socket closed when the server goes unreachable, stale unreachable status ignored, cancellation, collector errors not swallowed, offline mode, last sync time, malformed frames) and status undo through a real `ChoreDataSource` (404 undoes the local status, 500 keeps it, a system auto-reject keeps REJECTED on 404 but is undone on 409).
- `AuthRepositoryImplTest`: also the paired-mode user cache (local PIN/picture kept, server picture never saved, removed members dropped, other families untouched) and the fallback (connection refused and connect timeout use saved data; `UNAUTHORIZED`, another family's row and an empty cache still fail).
- `ConnectivityRepositoryImplTest`: 30s/5s adaptive polling and waking the poller on an outside health failure.
- `FormatSyncTimeTest`: "Last synced" formatting (same day vs earlier day).

## Networking notes
- `HttpClientFactory` resolves relative URLs against `BaseUrlProvider` in a suspend `HttpSend` interceptor (no `runBlocking`).
- Bearer token: `sessionBearerAuth` (in `HttpClientFactory`) reads the token from `TokenStorage` on every request. Ktor's `Auth` bearer provider was removed because it cached the first token and kept sending the previous user's token after logout or re-pairing. No refresh: the server issues non-expiring placeholder tokens (`dummy-jwt-<id>`); revisit when real expiring tokens land (#40).
- HTTP logging: bodies (PIN hashes, pairing tokens, photos) are logged only in debug builds (`LogLevel.ALL`), release uses `LogLevel.INFO`; the `Authorization` header is always sanitized. Debug comes from `AppBuildInfo` (domain `config`), bound per platform in `platformModule`: Android `FLAG_DEBUGGABLE`, JVM system property `familychore.debug` (set by the desktop `run`/`hotRun` tasks), iOS `Platform.isDebugBinary`.
- Server connectivity (#42, multi-device only):
  - `ConnectivityRepositoryImpl` polls `/health` every 30s while the server is reachable and every 5s while it is not. Any `checkHealth()` call updates `isServerReachable` at once and wakes the poller, so the interval switches immediately.
  - `ChoreDataSource.observeChoreSync` throws when the WebSocket fails or drops (for example `EOFException` when the server stops) and completes when the server closes it. Malformed frames are logged and skipped; `emit` sits outside any `try`.
  - `ChoreRepositoryImpl.observeRemoteChanges` never throws. On a drop or close it logs (Kermit), calls `checkHealth()` so the UI learns about the outage, waits (backoff 1s, 2s, 4s ... capped at 30s, ended early when the server becomes reachable), re-syncs chores, then reopens the socket. It returns nothing in offline mode and rethrows cancellation and collector errors.
  - Dead sockets: a server that vanishes without closing TCP (sleep, power loss, Wi-Fi switch) leaves the socket waiting without an error. Two guards close it: (1) each socket session is cancelled when `isServerReachable` goes from true to false (a stale `false` at connect time is ignored), then the normal reconnect loop runs; (2) a 15s heartbeat (`HttpClientFactory.WEBSOCKET_PING_INTERVAL`, same as the server `pingPeriod`). The OkHttp engine ignores the WebSockets plugin's `pingIntervalMillis`, so Android and JVM `platformModule` also set `pingInterval` on the OkHttp config. iOS (Darwin) relies on guard (1); its heartbeat is unverified.
  - Saved users: in paired mode `AuthRepositoryImpl.getCurrentUser` and `getFamilyMembers` save the server users in Room (`UserDao.replaceFamilyUsers` replaces the family's rows in one transaction, so removed members go; the local `pin` and `profilePicture` columns are kept; `profilePicture` is a device file path that is loaded and deleted, so a server value is never written into it). When the server cannot be reached (`NO_INTERNET`, which includes connection refused, `REQUEST_TIMEOUT`, `SERVICE_UNAVAILABLE`), they return the saved copy instead of the error. Other errors (`UNAUTHORIZED`, `NOT_FOUND`, ...) and a missing saved copy still fail; the saved current user must belong to the stored `familyId`.
  - `TokenStorage.lastSyncedAt` (DataStore `last_synced_at`) records each successful chore sync or pushed change; `ObserveConnectivityUseCase` exposes it on `ConnectivityStatus.lastSyncedAt` for the "Last synced" line.
  - `presentation/components/ConnectivityBanner` is the shared "Server disconnected" banner (M3 `errorContainer`, `CloudOff` icon, optional body and Retry) used by the auth screens and the dashboard. Strings: `connectivity_*` (EN/AR).
- `camera_error_unsupported_*` / `qr_error_unsupported_*` strings back the iOS/desktop fallback views for `CameraCaptureView` and `QrScannerView`.

## Preferences, session and locale
- `AppPreferencesRepository` (language, offline mode, server URL/name) and `SessionRepository` (token, family, user, clear) wrap `TokenStorage`. Presentation (ViewModels, `App.kt`) must use these, never `TokenStorage` directly.
- `AppLocaleApplier` (domain) applies the selected language per platform via `platformModule`: Android updates default locale + application resources, JVM sets the default locale. Android also re-applies the last language from a `ComponentCallbacks` on every configuration change (the activity handles rotation/locale itself, so the system would otherwise reset `Locale.getDefault()` and app resources to the device language). Compose layout direction is driven separately by the chosen language.
- TODO (iOS): `IosAppLocaleApplier` is a no-op until NSLocale/AppleLanguages handling is implemented and verified on a Mac.
- Android `CameraCaptureView` gets its `Context` from the `AndroidView` factory (not `LocalContext`) and uses a main-looper executor. Not verified on a device in this change.
- `presentation/permissions/rememberCameraPermissionManager` (expect/actual): Android keeps the in-flight callback in a remembered holder shared by the manager and the `RequestPermission` launcher result. Before T44 it was a plain local `var`, recreated on every recomposition, so the grant was dropped and the camera never opened. `RequestPermission` returns `true` at once when the permission is already granted, so no `checkSelfPermission`/`LocalContext` is needed. Desktop and iOS return `true`. Callers request from a `LaunchedEffect` keyed on the ViewModel's request counter, never during composition, and the ViewModel resets the counter to 0 on the result and ignores new requests while one is open (a second launch during the system dialog is refused with a denial that would drop the real grant).
- `BackgroundSyncScheduler` (domain) is implemented by `ChoreBackgroundSyncScheduler`, which delegates to the per-platform `ChoreSyncScheduler`; ViewModels depend only on the interface.
- `PairingToken.role` (nullable) is set by the invite generator when the invite targets a specific member; generic invites leave it null.
