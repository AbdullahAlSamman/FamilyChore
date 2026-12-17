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
- **Connectivity Monitoring**: Real-time server health tracking with a persistent connectivity banner for offline feedback.
- **Offline Resilience**: Immediate local persistence of transactions and display of cached data.

## Architecture
Follows the **MVI** pattern:
- **State**: one sealed `DashboardState<R>` (`Loading` | `Success<R>(shared: SharedDashboardData, role: R)` | `Error`). `SharedDashboardData` holds what both roles need (user, members, chores, transactions, current tab, connectivity, camera flags, chore images, proof viewer). The role payload is `ParentRoleState` (behavior items, assignee, add-chore/add-member forms, invite QR, PIN setup, pictures) or `ChildRoleState` (photo proof target, `isUploadingProof`), so parent-only data cannot exist on the child's state. `ParentDashboardState` / `ChildDashboardState` are typealiases, one sealed state per screen as the MVI skill expects.
- **Action**: `DashboardAction` covers navigation, refreshing, and awarding points.
- **ViewModels**: `BaseDashboardViewModel` holds the shared machinery (loading, role guard, observations, connectivity, language, refresh, logout, tabs, camera permission). `ParentDashboardViewModel` and `ChildDashboardViewModel` add the role-specific actions. Subclasses call `startDashboard()` at the end of their own `init`.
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
- Unit tests in `src/commonTest` for ViewModel logic and state transitions.

## Settings
- `SettingsState` is sealed (`Loading`, `Content`) and lives in `SettingsState.kt`; `SettingsViewModel` reads language via `AppPreferencesRepository`. Covered by `SettingsViewModelTest`.
- Dashboard ViewModels use `AppPreferencesRepository` instead of `TokenStorage`.
