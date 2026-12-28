# FamilyChore

KMP (Android, Desktop, iOS) family chore app + local Ktor server. Room = SSOT, offline-first, no external cloud/analytics.
Docs: read module `README.md` FIRST, then source. Roadmap/reference: `artifacts/` (read only on request).
Patterns live in skills (`android-presentation-mvi`, `android-data-layer`, `android-di-koin`, `android-navigation`, `android-validation`, `android-testing`, `material-design-3`); use them.

## Workflow rules
- After implementation + tests, update the touched module `README.md`.
- Tests must match implementation; no placeholder tests. Every phase ends with unit tests.
- Emulator/device checks follow the `verify-android` skill (unit-test pre-flight, gate checklist); results go in `qa/T<n>_<slug>.md`, committed with the ticket.
- No placeholder UI/files. Real features incl. permission requests (e.g. camera for QR). Unavoidable placeholder: add `TODO` with reason + document in module README. Need clarification: stop and ask.
- Commit message starts with ticket `T*` from branch name. Never commit unless asked.
- Features: all layers (data, domain, UI) via skills. Localize UI in English + Arabic.
- State = sealed interfaces/classes, not data class.
- Every server transaction logged (Kermit) and audited; transactions preserved in server + local DB.

## Architecture
- Modules: `:core`, `:feature:auth`, `:feature:dashboard`, `:app:shared`, `:app:androidApp`, `:app:desktopApp`, `:server`, `:build-logic` (convention plugins `familychore.*`). Each has README.
- Multi-tenancy: every entity/request scoped by `familyId`. Unified binary, role UI (Parent/Child).
- MVI: `State`/`Action`/`Event`; screens split `<Screen>Root` (DI, state, events) + `<Screen>Screen` (pure UI). Type-safe `@Serializable` nav.
- Interfaces in `core/domain/repository`, impls in `core/data/repository`; map DTO/Entity to domain model; expose `Flow`. Koin: `singleOf(::Impl) { bind<Interface>() }`; Context-dependent bindings in per-platform `platformModule`.
- Platform capabilities (camera etc.): domain interface + per-platform impl via repository, injected in ViewModel, surfaced on `State`. NEVER `@Composable` reading `LocalContext`.
- Pairing: QR handshake JSON `PairingToken` (ip, token, familyName, userId); mDNS discovery, IP cached in `TokenStorage` (token, familyId, userId).
- PIN: hashed SHA-256 at Repository level before storage/network; never plaintext. Multi-device mode also keeps a salted, slow hash on the device, only for local sign-in to view the last saved data while the server is down. Child PIN optional (`requiresPin`).
- Points: Room `Transaction` ledger = SSOT (Chore, Bonus, Penalty, Redemption). No deduction without parent approval. Chore proof = live photo only, no gallery.
- Dashboard: Parent 5 tabs (Overview, Tasks, Behavior, Rewards, Family); Child 3 tabs (Today, History, Store).
- FUTURE: HTTPS (currently cleartext for dev).

## Validation (SSOT in `core:domain/validation`, shared by clients + server)
- Validators return errors inheriting `core.domain.util.Error`; map to `UiText` in `ValidationMappers.kt`. Validate on field change + on submit.
- Server mirrors validation: failure = 400 + structured `ErrorResponse`; client `SafeCall` maps to `DataError.Network.VALIDATION_ERROR`.
- Letter fields accept Unicode letters of any language and the marks written on them, such as Arabic vowel marks (`isLetterOrMark`).

| Field | Allowed | Max | Notes |
| --- | --- | --- | --- |
| `familyName` | letters + spaces | 80 | >=1 letter |
| `parentNickname` | letters | 40 | >=1 letter |
| `nickname` | letters | 40 | >=1 letter |
| `pin` | digits | 8 | length 4-8 |
| `choreName` | letters + digits | 80 | >=1 letter/digit; not the name of a default behavior (`BehaviorDefaults`, any case) |
| `chorePoints` | integer | n/a | >0 and <=1000 |
| `penalty` | integer | n/a | 0-1000, default 0; only for a chore with a time window |
| `activeDays` | ISO days 1-7 | 7 | no day twice; weekly chore: >=1 day (`validateActiveDays`) |
| `behaviorName` | letters + spaces | 80 | length 3-80, trimmed |
| `behaviorPoints` | integer | n/a | >0 and <=1000; stored negative for a bad behavior |
| `behaviorComment` | any | 400 | optional note on behavior points; the child sees it |
| `rewardTitle` | letters + digits + spaces | 80 | >=1 letter |
| `rewardDescription` | any | 255 | optional |
| `rewardPointCost` | integer | n/a | >0 and <=10000 |
| `manualUrl` | IPv4:port | n/a | e.g. `192.168.1.2:2222` |
| `id` (chore, transaction, user, family) | any, generated | 50 | non-blank; `IdValidator`; new ids `randomUUID()` |
| reward request `id` | ASCII letters + digits + `-` | 50 | non-blank; no `_`, which marks ids derived from others (recurring chores, give-backs); `IdValidator.validateRewardRequestId` |
| `iconName` (chore, reward) | preset key, file name or device path | 4096 | optional; `ChoreValidator.validateIconName`; a preset change takes only `bundled:<preset>`, or `bundled:` to remove (`validatePresetIcon`); a reward takes only presets |

New input field: add row here + validator in `core:domain/validation`.

## Localization
Strings only in `composeResources/values/strings.xml` + `values-ar/strings.xml`. `snake_case`, `[feature]_[description]` or `[feature]_[type]_[description]` (`login_btn_submit`); generic (`ok`, `cancel`, `save`) unprefixed. ViewModels use `UiText`.

## Testing
JUnit5, AssertK, Turbine, `UnconfinedTestDispatcher`, Ktor MockEngine, in-memory Room, Okio FakeFileSystem. Fakes over mocks. Run `:core:allTests`, `:feature:dashboard:allTests`. Kotlin/Native test names: no `,` `(` `)` `.` `;` `:` in backtick names.

## Run
- Android: `./gradlew :app:androidApp:assembleDebug`
- Desktop: `./gradlew :app:desktopApp:run` (hot: `hotRun --auto`)
- Server: `./gradlew :server:run`
- iOS: open `app/iosApp` in Xcode
