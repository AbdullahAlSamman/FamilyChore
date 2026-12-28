package org.aals.family.chore.feature.dashboard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.chore_submit_outside_window
import familychore.core.generated.resources.chore_update_failed
import familychore.core.generated.resources.chore_update_not_on_server
import familychore.core.generated.resources.connectivity_action_blocked
import familychore.core.generated.resources.connectivity_back_online
import familychore.core.generated.resources.dashboard_load_failed_error
import familychore.core.generated.resources.dashboard_members_refresh_failed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map as flowMap
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.proofSubmissions
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ConnectivityStatus
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.formatSyncTime
import org.aals.family.chore.core.domain.util.getOrElse
import org.aals.family.chore.core.domain.util.map
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.SyncFamilyUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute
import kotlin.time.Duration.Companion.seconds

/**
 * Shared dashboard machinery: loading, role guard, observations, connectivity, language, refresh,
 * logout, tab selection and camera permission. Role specific actions live in the subclasses.
 *
 * Subclasses MUST call [startDashboard] at the end of their own `init` block, after their own
 * properties are initialised (loading is eager under unconfined dispatchers).
 */
abstract class BaseDashboardViewModel<R : Any>(
    private val expectedRole: UserRole,
    protected val authRepository: AuthRepository,
    protected val transactionRepository: TransactionRepository,
    protected val choreRepository: ChoreRepository,
    protected val rewardRepository: RewardRepository,
    private val observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val connectivityRepository: ConnectivityRepository,
    private val choreGenerationUseCase: ChoreGenerationUseCase,
    protected val appPreferences: AppPreferencesRepository,
    private val hardwareAvailabilityRepository: HardwareAvailabilityRepository,
    private val filterChoresForUser: FilterChoresForUserUseCase,
    private val pendingCounts: PendingCountsUseCase,
    private val syncFamily: SyncFamilyUseCase,
    protected val logger: Logger,
    protected val timeProvider: TimeProvider,
) : ViewModel() {

    protected val _state = MutableStateFlow<DashboardState<R>>(DashboardState.Loading)
    val state: StateFlow<DashboardState<R>> = _state.asStateFlow()

    protected val _events = Channel<DashboardEvent>()
    val events = _events.receiveAsFlow()

    private var observationsJob: Job? = null
    private var proofDownloadJob: Job? = null
    private var loadJob: Job? = null
    private var renewalJob: Job? = null

    /**
     * Latest connectivity status. Kept here because the status flow only emits on change, and both a
     * reload ([applyLoadedUser]) and a status arriving while [DashboardState.Loading] must not lose it.
     */
    private var lastConnectivity: ConnectivityStatus? = null

    protected fun startDashboard() {
        loadDashboardData()
        observeConnectivity()
        observeLanguage()
        observeRefusedChanges()
    }

    fun onAction(action: DashboardAction) {
        if (action.changesServerData && currentSuccess()?.shared?.canModify == false) {
            rejectWhileDisconnected(action)
            return
        }
        when (action) {
            // From the error screen there is no content to keep, so show the full loading spinner.
            DashboardAction.Refresh -> loadDashboardData(isRefreshing = currentSuccess() != null)
            DashboardAction.Logout -> {
                val success = _state.value as? DashboardState.Success
                val isOnline = success?.shared?.isServerReachable ?: false
                val familyId = success?.shared?.user?.familyId
                viewModelScope.launch { _events.send(DashboardEvent.Logout(isOnline, familyId)) }
            }
            is DashboardAction.ChangeTab -> {
                if (isTabAllowed(action.tab)) {
                    updateShared { it.copy(currentTab = action.tab) }
                    onChoresShown()
                } else {
                    logger.w { "Ignoring tab ${action.tab::class.simpleName} on $expectedRole dashboard" }
                }
            }
            DashboardAction.ReloadRewards -> currentSuccess()?.shared?.user?.familyId?.let { viewModelScope.launch { syncRewards(it) } }
            DashboardAction.RetryConnection -> viewModelScope.launch { connectivityRepository.checkHealth() }
            is DashboardAction.ChangeLanguage -> viewModelScope.launch { appPreferences.setLanguage(action.language) }
            DashboardAction.NavigateToSettings -> viewModelScope.launch { _events.send(DashboardEvent.NavigateToSettings) }
            DashboardAction.StartCameraCapture -> requestCameraPermission()
            is DashboardAction.OnCameraPermissionResult -> {
                // Reset the request counter so the screen's LaunchedEffect does not ask again when it re-enters
                // composition (tab switch, Settings round trip, dashboard reload).
                updateShared { it.copy(cameraPermissionRequestCount = 0, showCameraCapture = action.granted) }
                if (!action.granted) onCameraCancelled()
            }
            DashboardAction.CancelCameraCapture -> {
                updateShared { it.copy(cameraPermissionRequestCount = 0, showCameraCapture = false) }
                onCameraCancelled()
            }
            is DashboardAction.ViewPhotoProof -> openProofViewer(action.chore)
            is DashboardAction.SelectProof -> selectProof(action.index)
            DashboardAction.DismissPhotoProofViewer -> {
                proofDownloadJob?.cancel()
                proofDownloadJob = null
                updateShared { it.copy(proofViewer = null) }
            }
            is ParentDashboardAction -> handleParentAction(action)
            is ChildDashboardAction -> handleChildAction(action)
        }
    }

    /** Parent-only actions. Dashboards that are not parents ignore them (fail closed). */
    protected open fun handleParentAction(action: ParentDashboardAction) {
        logger.w { "Ignoring parent action ${action::class.simpleName} on $expectedRole dashboard" }
    }

    /** Child-only actions. Dashboards that are not children ignore them. */
    protected open fun handleChildAction(action: ChildDashboardAction) {
        logger.w { "Ignoring child action ${action::class.simpleName} on $expectedRole dashboard" }
    }

    /** Called after the user and members are loaded and the initial Success state is set. */
    protected open fun onDashboardLoaded() = Unit

    /** Collects what only this role shows; runs until the next load. */
    protected open fun CoroutineScope.observeRoleData(user: User) = Unit

    /** Another device changed the family's behavior list. */
    protected open suspend fun onRemoteBehaviorsChanged(familyId: String) = Unit

    /** A full sync failed; it may have stopped before this role's data. */
    protected open suspend fun onSyncFailed(familyId: String) = Unit

    /** The members were loaded or changed, here or on another device. */
    protected open fun onMembersChanged(familyMembers: List<User>) = Unit

    /** The chores or the tab changed: a role updates what depends on the chores and the time of day. */
    protected open fun onChoresShown() = Unit

    /** Called after the shared camera flag is cleared by [DashboardAction.CancelCameraCapture]. */
    protected open fun onCameraCancelled() = Unit

    /** Builds the role state for a freshly loaded user, carrying over [previous] across refreshes. */
    protected abstract fun initialRole(user: User, familyMembers: List<User>, previous: R?): R

    /** The tab shown first for this role. Must not depend on subclass properties (called during init). */
    protected abstract fun defaultTab(): DashboardTabRoute

    /** Tabs of other roles are rejected (fail closed). */
    protected abstract fun isTabAllowed(tab: DashboardTabRoute): Boolean

    protected fun loadDashboardData(isRefreshing: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (isRefreshing) {
                updateShared { it.copy(isRefreshing = true) }
            } else {
                _state.value = DashboardState.Loading
            }

            authRepository.getCurrentUser()
                .onSuccess { user ->
                    if (user.role != expectedRole) {
                        // The route only selects which dashboard runs; the real role decides. Fail closed.
                        logger.w { "Role mismatch: route expects $expectedRole but user is ${user.role}" }
                        observationsJob?.cancel()
                        _state.value = DashboardState.Loading
                        _events.send(DashboardEvent.RoleMismatch(user.role))
                        return@onSuccess
                    }
                    applyLoadedUser(user)
                }
                .onFailure { error ->
                    logger.e { "Failed to load dashboard data: $error" }
                    _state.value = DashboardState.Error(
                        UiText.StringResource(Res.string.dashboard_load_failed_error)
                    )
                }
        }
    }

    private suspend fun applyLoadedUser(user: User) {
        var membersFailed = false
        val familyMembers = authRepository.getFamilyMembers(user.familyId).getOrElse { error ->
            logger.w { "Members of family ${user.familyId} not refreshed: $error" }
            membersFailed = true
            currentSuccess()?.shared?.familyMembers?.ifEmpty { null }
                ?: authRepository.getSavedFamilyMembers(user.familyId)
        }
        val currentLang = appPreferences.getLanguage()
        val isOffline = appPreferences.getOfflineMode() ?: false

        val previous = _state.value as? DashboardState.Success
        val previousShared = previous?.shared

        _state.value = DashboardState.Success(
            shared = SharedDashboardData(
                user = user,
                language = currentLang,
                familyMembers = familyMembers,
                transactions = previousShared?.transactions ?: emptyList(),
                chores = previousShared?.chores ?: emptyList(),
                rewards = previousShared?.rewards ?: emptyList(),
                rewardRequests = previousShared?.rewardRequests ?: emptyList(),
                rewardListStatus = previousShared?.rewardListStatus ?: ListStatus.NOT_LOADED,
                currentTab = previousShared?.currentTab ?: defaultTab(),
                isOfflineMode = isOffline,
                isRefreshing = false,
                isCameraAvailable = hardwareAvailabilityRepository.hasCamera(),
                choreImages = previousShared?.choreImages ?: emptyMap(),
            ).withConnectivity(lastConnectivity),
            role = initialRole(user, familyMembers, previous?.role),
        )

        onDashboardLoaded()
        if (membersFailed) {
            // Launched, as sending waits for the screen to collect.
            viewModelScope.launch {
                _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.dashboard_members_refresh_failed)))
            }
        }

        observationsJob?.cancel()
        observationsJob = viewModelScope.launch {
            // Single-device mode only (the use case checks); with a server its chore job does it (T40).
            choreGenerationUseCase(user.familyId)

            // Without a session the server refuses both; the renewed session loads the dashboard again.
            val hasSession = !isOffline && !observeConnectivityUseCase().first().isViewOnly

            if (hasSession) {
                // Send changes queued earlier, e.g. just before the app was closed.
                launch { syncAll(user.familyId) }
            }

            observeRoleData(user)
            observeRewards(user)

            val transactionFlow = if (user.role == UserRole.PARENT) {
                transactionRepository.getTransactionsForFamily(user.familyId)
            } else {
                transactionRepository.getTransactionsForUser(user.id)
            }

            transactionFlow
                .onEach { transactions ->
                    updateShared { currentState ->
                        fun User.withPoints() = copy(points = transactions.filter { it.userId == id }.sumOf { it.amount })
                        currentState.copy(
                            transactions = transactions,
                            familyMembers = currentState.familyMembers.map { it.withPoints() },
                            user = currentState.user.withPoints()
                        )
                    }
                }
                .launchIn(this)

            // Empty only if members were never saved here: keep what the load found.
            val memberFlow = authRepository.observeFamilyMembers(user.familyId).flowMap { it.ifEmpty { familyMembers } }
            memberFlow
                .onEach { members ->
                    updateShared { it.withMembers(members) }
                    onMembersChanged(members)
                }
                .launchIn(this)

            val choreFlow = if (user.role == UserRole.PARENT) {
                choreRepository.getChoresForFamily(user.familyId)
            } else {
                choreRepository.getChoresForUser(user.id)
            }

            choreFlow
                .combine(memberFlow) { rawChores, members -> rawChores to members }
                .onEach { (rawChores, members) ->
                    val filteredChores = filterChoresForUser(rawChores, user, timeProvider.now())
                    val counts = pendingCounts(rawChores, filteredChores, user, members)
                    val choreImages = filteredChores
                        .mapNotNull { chore -> chore.iconName?.let { chore.id to it } }
                        .toMap()
                    updateShared { it.copy(chores = filteredChores, pendingCounts = counts, choreImages = choreImages) }
                    onChoresShown()
                }
                .launchIn(this)

            if (hasSession) {
                // Keep the websocket collection active; the repository upserts into Room (which re-emits
                // through the chore flow above) and reconnects on its own. The catch is a safeguard: a
                // failure here must never cancel the sibling Room collections or crash the app.
                choreRepository.observeRemoteChanges(user.familyId)
                    .onEach { change -> logger.d { "Received remote change: $change" } }
                    // Not in the pull below: conflate would drop one kind of notice for the other.
                    .onEach { change ->
                        when (change) {
                            RemoteChange.Subscribed -> launch { syncAll(user.familyId) }
                            RemoteChange.Behaviors -> launch { onRemoteBehaviorsChanged(user.familyId) }
                            RemoteChange.Rewards -> launch { syncRewards(user.familyId) }
                            RemoteChange.Members -> launch {
                                authRepository.getFamilyMembers(user.familyId)
                                    .onFailure { logger.w { "Members not refreshed after a change: $it" } }
                            }
                            RemoteChange.Chore, RemoteChange.Ledger -> Unit
                        }
                    }
                    .filter { it == RemoteChange.Ledger }
                    .conflate() // a slow pull must not hold up the socket
                    .onEach {
                        transactionRepository.syncTransactions(user.familyId)
                            .onFailure { logger.w { "Transaction sync after a ledger change failed: $it" } }
                    }
                    .catch { error -> logger.e(error) { "Remote chore sync stopped" } }
                    .launchIn(this)
            }
        }
    }

    private fun CoroutineScope.observeRewards(user: User) {
        rewardRepository.getRewards(user.familyId)
            .onEach { rewards -> updateShared { it.copy(rewards = rewards) } }
            .launchIn(this)
        val requests = if (user.role == UserRole.PARENT) {
            rewardRepository.getRequestsForFamily(user.familyId)
        } else {
            rewardRepository.getRequestsForUser(user.familyId, user.id)
        }
        requests
            .onEach { list -> updateShared { it.copy(rewardRequests = list) } }
            .launchIn(this)
        rewardRepository.getListStatus(user.familyId)
            .onEach { status -> updateShared { it.copy(rewardListStatus = status) } }
            .launchIn(this)
    }

    private suspend fun syncRewards(familyId: String) {
        rewardRepository.syncRewards(familyId).onFailure { logger.w { "Rewards not refreshed: $it" } }
    }

    /** Tells the user when the server refused a queued change of this family for good. */
    private fun observeRefusedChanges() {
        merge(choreRepository.refusedChanges, transactionRepository.refusedChanges)
            .onEach { change ->
                val familyId = currentSuccess()?.shared?.user?.familyId
                if (familyId == null || change.familyId == familyId) {
                    _events.send(DashboardEvent.ShowMessage(change.toUiText()))
                }
            }
            .launchIn(viewModelScope)
    }

    /** After a change of this device: brings what the server made of it, also when the socket is down. */
    protected suspend fun syncAfterChange(familyId: String) {
        if (currentSuccess()?.shared?.canModify == true) syncAll(familyId)
    }

    private suspend fun syncAll(familyId: String) {
        syncFamily(familyId).onFailure { afterFailedSync(familyId) }
    }

    /** A full sync may stop before the rewards; one try of their own makes the tab show them or "Retry". */
    private suspend fun afterFailedSync(familyId: String) {
        onSyncFailed(familyId)
        if (rewardRepository.getListStatus(familyId).first() == ListStatus.NOT_LOADED) syncRewards(familyId)
    }

    /**
     * Tells the user a chore status change (submit, approve, decline) failed instead of failing silently.
     * 404 means the server never received the chore, so the repository undid the change (T43).
     */
    protected suspend fun reportChoreUpdateFailure(action: String, error: DataError) {
        logger.e { "Failed to $action chore: $error" }
        val message = when (error) {
            DataError.Network.NOT_FOUND -> Res.string.chore_update_not_on_server
            DataError.Network.OUTSIDE_TIME_WINDOW -> Res.string.chore_submit_outside_window
            else -> Res.string.chore_update_failed
        }
        _events.send(DashboardEvent.ShowMessage(UiText.StringResource(message)))
    }

    /** True while a camera permission request is open (asked, no result yet). */
    private fun isCameraPermissionRequestOpen(): Boolean =
        (currentSuccess()?.shared?.cameraPermissionRequestCount ?: 0) > 0

    /**
     * Asks for the camera permission unless a request is already open. A second launch while the system
     * dialog is up is refused by Android with an empty (denied) result, which would consume the pending
     * callback and drop the user's real grant (T44 double tap).
     * Returns false when the request was ignored.
     */
    protected fun requestCameraPermission(): Boolean {
        if (isCameraPermissionRequestOpen()) {
            logger.d { "Ignoring camera request: a permission request is already open" }
            return false
        }
        updateShared { it.copy(cameraPermissionRequestCount = it.cameraPermissionRequestCount + 1) }
        return true
    }

    /** The current Success state, or null while loading or after an error. */
    protected fun currentSuccess(): DashboardState.Success<R>? = _state.value as? DashboardState.Success

    protected fun updateShared(update: (SharedDashboardData) -> SharedDashboardData) {
        _state.update { currentState ->
            if (currentState is DashboardState.Success) currentState.copy(shared = update(currentState.shared)) else currentState
        }
    }

    protected fun updateRole(update: (R) -> R) {
        _state.update { currentState ->
            if (currentState is DashboardState.Success) currentState.copy(role = update(currentState.role)) else currentState
        }
    }

    private fun openProofViewer(chore: Chore) {
        val submissions = chore.proofSubmissions()
        updateShared { it.copy(proofViewer = ProofViewerState(chore = chore, submissions = submissions)) }
        loadProof(0)
    }

    private fun selectProof(index: Int) {
        val viewer = currentSuccess()?.shared?.proofViewer ?: return
        if (index !in viewer.submissions.indices || index == viewer.selectedIndex) return
        updateShared { it.copy(proofViewer = viewer.copy(selectedIndex = index, image = ProofImage.Loading)) }
        loadProof(index)
    }

    private fun loadProof(index: Int) {
        proofDownloadJob?.cancel()
        val viewer = currentSuccess()?.shared?.proofViewer ?: return
        val proof = viewer.submissions.getOrNull(index)
        if (proof == null) {
            updateShared { it.copy(proofViewer = it.proofViewer?.copy(image = ProofImage.Unavailable)) }
            return
        }
        proofDownloadJob = viewModelScope.launch {
            val downloaded: Result<ProofImage, DataError> =
                choreRepository.downloadPhotoProof(viewer.chore.familyId, viewer.chore.id, proof.fileId)
                    .map { ProofImage.Loaded(it) }
            val image = downloaded.getOrElse { error ->
                logger.e { "Failed to download proof ${proof.fileId}: $error" }
                ProofImage.Unavailable
            }
            updateShared { shared ->
                val current = shared.proofViewer
                // Ignore a late result for a page the user already left.
                if (current == null || current.selectedIndex != index) shared
                else shared.copy(proofViewer = current.copy(image = image))
            }
        }
    }

    /** The saved members carry no points: they keep the ones shown, which come from the ledger. */
    private fun SharedDashboardData.withMembers(members: List<User>): SharedDashboardData {
        val points = familyMembers.associate { it.id to it.points }
        val self = members.find { it.id == user.id }
        return copy(
            familyMembers = members.map { member ->
                member.copy(points = points[member.id] ?: transactions.filter { it.userId == member.id }.sumOf { it.amount })
            },
            user = if (self == null) user else user.copy(nickname = self.nickname, requiresPin = self.requiresPin)
        )
    }

    private fun observeConnectivity() {
        var wasReachable = true
        observeConnectivityUseCase()
            .onEach { status ->
                lastConnectivity = status
                updateShared { it.withConnectivity(status) }
                val reconnected = !wasReachable && status.isServerReachable
                wasReachable = status.isServerReachable
                when {
                    !status.isServerReachable -> renewalJob?.cancel()
                    // Not only on reconnect: the server may be back, or its outage unnoticed, before this screen opened.
                    status.isViewOnly -> renewSession()
                    reconnected && !status.isOfflineMode -> onServerReconnected()
                }
            }
            .launchIn(viewModelScope)
    }

    /** Asks for the session of a view-only user until the server decides; stops when the server is lost again. */
    private fun renewSession() {
        if (renewalJob?.isActive == true) return
        renewalJob = viewModelScope.launch {
            while (true) {
                when (val renewal = authRepository.renewSession()) {
                    SessionRenewal.Renewed -> return@launch onSessionRenewed()
                    SessionRenewal.NotNeeded -> return@launch
                    SessionRenewal.SignInNeeded ->
                        return@launch _events.send(DashboardEvent.SignInAgain(currentSuccess()?.shared?.user?.familyId))
                    is SessionRenewal.Postponed -> {
                        logger.w { "No server session yet (${renewal.error}); asking again in $RENEWAL_RETRY" }
                        delay(RENEWAL_RETRY)
                    }
                }
            }
        }
    }

    /** Everything on screen came from saved data: reload and sync before saying it is up to date. */
    private suspend fun onSessionRenewed() {
        loadDashboardData(isRefreshing = currentSuccess() != null)
        loadJob?.join()
        val familyId = currentSuccess()?.shared?.user?.familyId ?: return
        syncFamily(familyId)
            .onSuccess { _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.connectivity_back_online))) }
            .onFailure { afterFailedSync(familyId) }
    }

    /** Copies [status] onto the shared state; `null` (no status received yet) leaves it unchanged. */
    private fun SharedDashboardData.withConnectivity(status: ConnectivityStatus?): SharedDashboardData {
        if (status == null) return this
        return copy(
            isOfflineMode = status.isOfflineMode,
            isServerReachable = status.isServerReachable,
            isViewOnly = status.isViewOnly,
            // Formatted on every apply so a reload never shows a stale "x minutes ago".
            lastSyncedLabel = status.lastSyncedAt?.let { at -> formatSyncTime(at, timeProvider.now()) },
        )
    }

    /** Server back: retry a failed load, else reload (send queue, pull outage changes, reload members) and notify. */
    private fun onServerReconnected() {
        when (val current = _state.value) {
            is DashboardState.Error -> {
                logger.i { "Server reachable again; retrying the dashboard load" }
                loadDashboardData()
            }
            is DashboardState.Success -> {
                val familyId = current.shared.user.familyId
                logger.i { "Server reachable again; re-syncing family $familyId" }
                viewModelScope.launch {
                    loadDashboardData(isRefreshing = true)
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.connectivity_back_online)))
                }
            }
            DashboardState.Loading -> Unit
        }
    }

    /** A data-changing action arrived while the server is down: drop it, close the camera if open, explain why. */
    private fun rejectWhileDisconnected(action: DashboardAction) {
        logger.w { "Ignoring ${action::class.simpleName}: server unreachable" }
        if (currentSuccess()?.shared?.showCameraCapture == true) {
            updateShared { it.copy(showCameraCapture = false) }
            onCameraCancelled()
        }
        viewModelScope.launch {
            _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.connectivity_action_blocked)))
        }
    }

    private fun observeLanguage() {
        appPreferences.language
            .onEach { newLang -> updateShared { it.copy(language = newLang) } }
            .launchIn(viewModelScope)
    }

    private companion object {
        val RENEWAL_RETRY = 30.seconds
    }
}
