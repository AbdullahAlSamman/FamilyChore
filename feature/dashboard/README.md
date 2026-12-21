# Dashboard Feature Module (:feature:dashboard)

## Purpose
The `:feature:dashboard` module provides the main user interface after successful authentication. It implements a role-based experience tailored for Parents (Admins) and Children.

## Key Features
- **Role-Based Navigation**:
    - **Parents**: 5-tab system (Overview, Tasks, Behavior, Rewards, Family).
    - **Children**: 3-tab system (Today, History, Store).
- **Points Economy Interaction**:
    - **Behavior Management**: Parents can award/deduct points using a grid of predefined behaviors (Do/Don'ts).
    - **Transaction History**: Real-time localized ledger showing point movements with visual indicators. Default behavior notes are automatically localized in the UI.
- **Server disconnected (multi-device)**: when the paired server is unreachable the dashboard stays up and shows cached Room data. A "Server disconnected" banner under the top bar (both roles, every tab) explains that changes are paused, shows "Last synced", and offers Retry (`DashboardAction.RetryConnection`, an immediate health check). It slides away when the server is back, and a "Back online" snackbar appears while the dashboard reloads and re-syncs.
    - Changes are paused through one rule: `SharedDashboardData.canModify` (`isOfflineMode || isServerReachable`). `BaseDashboardViewModel.onAction` drops every action whose `DashboardAction.changesServerData` is true, closes the camera if it is open, and shows `connectivity_action_blocked`. Buttons for those actions are disabled from the same flag. A new action that writes to the server must be added to `changesServerData`.
    - Allowed while disconnected: tabs, refresh, language, settings, logout, viewing chores/history/proofs, and the add-chore form's draft picture (`NEW_CHORE_ID`, local until the chore is created).
    - Single-device offline mode never shows the banner (`isDisconnected` is false) and never pauses changes.
    - Opening while the server is down: `getCurrentUser`/`getFamilyMembers` return the users saved in Room (see `core` README), so the dashboard shows saved data with the banner instead of an error. If nothing is saved, the error screen offers Retry (`DashboardAction.Refresh`, `connectivity_btn_retry`).
    - `BaseDashboardViewModel` keeps the latest `ConnectivityStatus` and applies it on every (re)load, so a refresh never clears the banner, the change block or "Last synced", and a status that arrives while loading is not lost.
    - When the server is back: after a failed load the dashboard loads again; otherwise the dashboard reloads (`Refresh`: user and members, then the sync below), then "Back online" is shown.
- **Pending sync (T51, multi-device)**: every dashboard load (start, Refresh, reconnect) calls `syncChores` and `syncTransactions` after chore generation, which first send the changes still queued in Room (see `core` README) and then pull. So a change made just before the app closed, or in the moment before the outage was noticed, reaches the server on the next start. Single-device mode never syncs. `BaseDashboardViewModel.observeRefusedChanges` merges `ChoreRepository.refusedChanges` and `TransactionRepository.refusedChanges` and shows a snackbar for the current family (`RefusedChangeMessages.kt`: `sync_refused_chore_create`, `sync_refused_chore_status`, `sync_refused_points`, EN + AR). A refusal found while no dashboard is open (e.g. Android background sync) is shown when the next dashboard opens. `ParentDashboardViewModel` passes `ChoreStatusConfirmation` with the approve bonus (`APPROVED`) and the reject penalty (`REJECTED`), so no points are sent for a status the server refused; behavior awards wait for nothing. A new chore's custom picture is not part of the chore: `createChore` sends the preset key only, then `saveChoreImageFromPath` attaches the picture (sent with the queued create when the server is unreachable).
    - The WebSocket collection has a `catch` as a safeguard so a sync failure can never cancel the Room chore/transaction collections in the same job or crash the app.
- **Recurring chores (T40)**: `BaseDashboardViewModel` calls `ChoreGenerationUseCase` on load; the use case does nothing unless single-device mode is on. With a server, its chore job creates and auto-rejects instances and the dashboard receives them over the WebSocket/sync.
- **Offline Resilience**: Immediate local persistence of transactions and display of cached data.
- **Ids (T43)**: `ParentDashboardViewModel` creates chores and transactions (approve bonus, decline penalty, behavior points) with `randomUUID()`, so they fit the server `varchar(50)` id columns. The old `chore_<assignee>_<millis>` / `tr_<user>_<chore>_<millis>` ids were 55+ characters and the server refused them.
- **Failed chore updates (T43)**: when submit (child), approve or decline (parent) fails, `BaseDashboardViewModel.reportChoreUpdateFailure` shows a snackbar instead of only logging: "This task was never saved on the server, so the change was undone" for 404 (the repository undid the local status), otherwise "Could not update the task. Please try again." (`chore_update_not_on_server` / `chore_update_failed`, EN + AR). Re-sending chores that never reached the server is tracked in #51.

## Architecture
Follows the **MVI** pattern:
- **State**: one sealed `DashboardState<R>` (`Loading` | `Success<R>(shared: SharedDashboardData, role: R)` | `Error`). `SharedDashboardData` holds what both roles need (user, members, chores, transactions, current tab, connectivity, camera flags, chore images, proof viewer). The role payload is `ParentRoleState` (behavior items, assignee, add-chore/add-member forms, invite QR, PIN setup, pictures) or `ChildRoleState` (photo proof target, `isUploadingProof`), so parent-only data cannot exist on the child's state. `ParentDashboardState` / `ChildDashboardState` are typealiases, one sealed state per screen as the MVI skill expects.
- **Action**: `DashboardAction` covers navigation, refreshing, and awarding points.
- **ViewModels**: `BaseDashboardViewModel` holds the shared machinery (loading, role guard, observations, connectivity, language, refresh, logout, tabs, camera permission). Camera permission: `StartCameraCapture` / `StartPhotoProofCapture` increment `cameraPermissionRequestCount` through `requestCameraPermission()`, which ignores the tap while a request is already open (count > 0): Android refuses a second launch with a denial that would consume the pending callback and drop the user's real grant, so a double tap asks once and the child keeps the first chore as proof target; `ChildDashboardScreen` and the Family tab request the permission in a `LaunchedEffect` keyed on it; `OnCameraPermissionResult` and `CancelCameraCapture` reset it to 0, so re-entering composition (tab switch, Settings, reload) never asks again by itself. A denial closes the camera and clears the child's proof target (the parent keeps the picture source dialog). `ParentDashboardViewModel` and `ChildDashboardViewModel` add the role-specific actions. Subclasses call `startDashboard()` at the end of their own `init`.
- **Actions**: `ParentDashboardAction` and `ChildDashboardAction` (sealed, nested in `DashboardAction.kt`) mark role-only actions; the other dashboard ignores them (logged, fail closed). Child cannot award points, approve or decline chores, or manage the family.
- **Role routes**: `ParentDashboardRoute` / `ChildDashboardRoute`. The route only selects the ViewModel. Each ViewModel verifies the real role from `getCurrentUser()` and emits `DashboardEvent.RoleMismatch`, which navigates to the matching dashboard (`navigateToDashboardFor`). Auth passes the role on completion (`onOnboardingComplete(UserRole?)`); the QR join path takes it from `PairingToken.role` and falls back to the child dashboard when absent.
- **Use cases** (`domain/usecase`): `FilterChoresForUserUseCase` (visible chores per role) and `PendingCountsUseCase` (tab/member badge counts), both unit tested.
- **Tabs**: `DashboardTabRoute` is split into `ParentTabRoute` (Overview, Tasks, Behavior, Rewards, Family) and `ChildTabRoute` (Today, History, Store). `ChangeTab` ignores tabs of the other role (`isTabAllowed`). Each role screen (`ParentDashboardScreen`, `ChildDashboardScreen`) has an exhaustive `when` over the tabs and shares only the `DashboardShell` scaffold (top bar, connectivity banner, tab bar, loading/error).
- **Actions** stay one `DashboardAction` type with the two role marker interfaces (the ViewModels enforce the role). Splitting the action type itself is not needed for the state guarantees.

## Photo proof viewer
- `ProofViewerState` (in `SharedDashboardData`) pages through every submission of a chore, newest first (`Chore.proofSubmissions()`); `ProofImage` is sealed (`Loading`, `Loaded`, `Unavailable`). Actions `ViewPhotoProof`, `SelectProof(index)`, `DismissPhotoProofViewer` are shared and handled in `BaseDashboardViewModel`; late downloads for a page the user already left are ignored.
- `ProofViewerDialog` (components): parent gets Approve/Decline while the chore is PENDING_APPROVAL/COMPLETED, so a new photo can be compared with declined ones; a child opens it read-only from the Today card ("Previous proofs").
- Invite QR after adding a member takes the role from the created user (`showInviteQr(userId, role)`), not from the member list, which is still being refreshed.

## Placeholders (documented exceptions)
- **Rewards tab (parent) and Store tab (child)** render a plain `Text`. Why: no rewards/redemption domain exists yet (the Transaction ledger has no Redemption flow). What: `ParentRewardsRoute` and `ChildRewardsRoute` content. Where: `DashboardScreen.kt` (`ParentDashboardScreen`, `ChildDashboardScreen`), each marked with a `TODO`. When: replace when the Rewards phase (Redemption transactions, parent approval) is built.
- **Navigation**: Type-safe routing using Kotlin Serialization sub-routes within the Dashboard.

## Dependencies
- `:core`: Domain models, repositories, and UI utilities.
- **Compose Multiplatform**: Shared UI implementation.
- **Koin**: Dependency injection.

## Testing
- Unit tests in `src/commonTest` for ViewModel logic and state transitions. `ParentDashboardViewModelTest` checks that created chore, approve and behavior transaction ids are UUIDs that pass `IdValidator`. A new chore with a custom picture is created without the temp path, and the picture is then attached with `saveChoreImageFromPath`. Parent approve/decline and child submit failures show the matching message (`isMessage` helper in `Fakes.kt`; `FakeChoreRepository.updateStatusError` makes status changes fail).
- `DashboardDisconnectedTest`: a dropped chore socket keeps the dashboard alive, banner flags, writes rejected with a message (parent approve, child submit, photo proof after the drop), reads still allowed, offline mode unaffected, reconnect re-sync, reload and "Back online", Retry, "Last synced" label, banner and "Last synced" kept across a refresh, a drop during loading applied after load, opening with the server down, failed load retried on reconnect and from the error screen, every load sends queued changes once (none in single-device mode), refused queued changes shown for this family only.

## Settings
- `SettingsState` is sealed (`Loading`, `Content`) and lives in `SettingsState.kt`; `SettingsViewModel` reads language via `AppPreferencesRepository`. Covered by `SettingsViewModelTest`.
- Dashboard ViewModels use `AppPreferencesRepository` instead of `TokenStorage`.
