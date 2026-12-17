# Server Module (:server)

## Purpose
The `:server` module contains the Ktor backend application. It serves as the local family hub, managing data isolation and synchronization between family members.

## Key Features
- **Pairing & Onboarding**: Handles QR-based family setup and device pairing via short-lived tokens.
- **PIN Authentication**: Implements user-specific 4-digit PIN verification.
- **Points Economy**: Manages family transactions (Chores, Bonuses, Penalties) and reward catalogs.
- **Family Isolation**: Implements multi-tenancy using scoped routing and `familyId` identifiers.
- **Proof history**: every photo upload adds a `chore_proofs` row (`SUBMITTED`) and sets `chores.proof_file_id` (the submission under review). Status changes update the row in the same DB transaction: approve → `APPROVED`, reject → `REJECTED`, sent back from review (PENDING_APPROVAL/COMPLETED → PENDING/IN_PROGRESS) → `DECLINED` and the pointer is cleared, so the child must take a new live photo. Same-status and forward moves keep the proof. Files are never deleted: parents compare attempts, and the table is the proof audit trail (Kermit logs each change). Chores carry their history in `ChoreDto.proofs` (newest first).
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
- Uses `ktor-server-test-host` for endpoint verification (`PhotoProofRoutesTest`: proof history stays downloadable, non-proof files in a chore folder get 404).
- Coverage: `./gradlew :server:koverHtmlReport` (report in `server/build/reports/kover/html/`). The server is also part of the merged root report (`./gradlew :koverHtmlReport`).
