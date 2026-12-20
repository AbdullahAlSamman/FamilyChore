# Server Module (:server)

## Purpose
The `:server` module contains the Ktor backend application. It serves as the local family hub, managing data isolation and synchronization between family members.

## Key Features
- **Pairing & Onboarding**: Handles QR-based family setup and device pairing via short-lived tokens.
- **PIN Authentication**: Implements user-specific 4-digit PIN verification.
- **Points Economy**: Manages family transactions (Chores, Bonuses, Penalties) and reward catalogs.
- **Family Isolation**: Implements multi-tenancy using scoped routing and `familyId` identifiers.
- **Proof history**: every photo upload adds a `chore_proofs` row (`SUBMITTED`) and sets `chores.proof_file_id` (the submission under review). Status changes update the row in the same DB transaction: approve → `APPROVED`, reject → `REJECTED`, sent back from review (PENDING_APPROVAL/COMPLETED → PENDING/IN_PROGRESS) → `DECLINED` and the pointer is cleared, so the child must take a new live photo. Same-status and forward moves keep the proof. Files are never deleted: parents compare attempts, and the table is the proof audit trail (Kermit logs each change). Chores carry their history in `ChoreDto.proofs` (newest first).
- **Id validation (T43)**: `POST /family/{familyId}/chores` and `POST /{familyId}/transactions` check every id field (`id`, `familyId`, `assignedTo`/`userId`, `createdBy`, `parentChoreId`/`adminId`) with the shared `IdValidator` via `validation/IdFieldValidation.kt`. Longer than 50 characters or blank gives 400 `ErrorResponse` with `validationErrors` (`errorCode` `TOO_LONG`/`BLANK`) and a Kermit warning (the transaction warning logs only the first 50 characters of the id and its length), instead of a 500 from the `varchar(50)` insert. A missing or blank chore `id` still means the server picks a UUID.
- **Chore icon (T43)**: `chores.icon_name` is `text` (was `varchar(100)`); the create route caps it with the shared `ChoreValidator.validateIconName` (4096 characters, Linux `PATH_MAX`; over the cap gives 400 with an `iconName` validation error). It holds a preset key (`bundled:...`), a stored file name (`<uuid>_<original name>`), or, until the image upload replaces it, the creating device's local file path; long names used to fail the insert with 500. SQLite stores `varchar` and `text` alike, so existing databases need no migration.
- **Idempotent transaction create (T51)**: clients queue a transaction and send it again until the server confirms it, so `POST /{familyId}/transactions` records each id once. `SqlTransactionRepository.addTransaction` checks the id and inserts in the same DB transaction and returns `AddTransactionResult`: `Created` (201, points updated), `AlreadyRecorded` (200, same id and family: a retry, points unchanged, Kermit info) or `IdInUse` (409, the id belongs to another family, Kermit warning). Chore create was already idempotent the same way (200 for a retry, 409 for another family's id).
- **Known gap (TODO, issue #39)**: approving a chore and writing its points transaction are two calls (PATCH status, then POST transaction). Since T51 the client queues a transaction that does not reach the server, and holds an approve bonus or reject penalty until the server has confirmed that status (cancelled otherwise), but the two writes are still separate calls. Fix with a server-side ledger write in the status change (#39 audit item).
- **Proof download**: `GET /family/{familyId}/chores/{choreId}/proof/{fileId...}` serves only files recorded as that chore's proofs (history, or the legacy `proof_file_id` for chores stored before history existed); other files in the chore folder (e.g. its icon) get 404.
- **Known gap (TODO, issue #40)**: Tokens are `dummy-jwt-<id>` and not validated, so role/family checks (parent-only approval, `/pair/generate`, PIN setup/throttling, add-user) are not enforced yet.
- **Known gap (TODO, to be added to issue #40; #40 currently lists only `GET /auth/families`)**: cross-family exposure on the LAN. `GET /auth/families`, `GET /auth/family/{familyId}/users` and `GET /auth/user/{userId}` need no token, so any device on the network can list every family and its members and enter a child without a PIN from Welcome. Proof downloads are also unauthenticated (only scoped to the chore). Fix with the #40 token/principal design.
- **Data Sovereignty**: Designed for home-lab deployment (no external data tracking).
- **Serialization**: uses KotlinX Serialization for all JSON responses.

## Dependencies
- `:core`: Uses shared domain models and `Result` wrapper.
- **Ktor Server**: Netty engine, Content Negotiation (JSON), Routing.
- **Logback**: Server logging.

## Consumers
- All client applications (`:app:*`) via REST and WebSockets.

## Testing
- Integration tests are located in `src/test`.
- Uses `ktor-server-test-host` for endpoint verification (`PhotoProofRoutesTest`: proof history stays downloadable, non-proof files in a chore folder get 404; `IdValidationRoutesTest`: over-long chore/transaction ids get 400 and are not stored, UUID ids are created, a missing chore id still gets a server id, a retried transaction gets 200 and is stored once, another family's transaction id gets 409; `SqlTransactionRepositoryTest`: the same transaction twice changes the points once, another family's id changes nothing; `ChoreIconNameRoutesTest`: a long local image path and an uploaded file with a long name are stored as the icon, exactly the cap is accepted and one character over gets 400).
- Coverage: `./gradlew :server:koverHtmlReport` (report in `server/build/reports/kover/html/`). The server is also part of the merged root report (`./gradlew :koverHtmlReport`).
