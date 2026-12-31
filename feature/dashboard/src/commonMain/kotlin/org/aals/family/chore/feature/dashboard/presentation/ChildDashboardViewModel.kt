package org.aals.family.chore.feature.dashboard.presentation

import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.chore_submit_outside_window
import familychore.core.generated.resources.proof_too_large
import familychore.core.generated.resources.proof_upload_failed
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.usecase.SyncFamilyUseCase
import org.aals.family.chore.core.domain.util.DataError import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTodayRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute

/**
 * Child dashboard: today's chores, history, the store, requesting approval and capturing photo proof.
 * Children never award points, approve/decline chores or manage the family; those actions are
 * [ParentDashboardAction]s that the base class ignores here.
 */
class ChildDashboardViewModel(
    authRepository: AuthRepository,
    transactionRepository: TransactionRepository,
    choreRepository: ChoreRepository,
    rewardRepository: RewardRepository,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    connectivityRepository: ConnectivityRepository,
    choreGenerationUseCase: ChoreGenerationUseCase,
    appPreferences: AppPreferencesRepository,
    hardwareAvailabilityRepository: HardwareAvailabilityRepository,
    filterChoresForUser: FilterChoresForUserUseCase,
    pendingCounts: PendingCountsUseCase,
    syncFamily: SyncFamilyUseCase,
    logger: Logger,
    timeProvider: TimeProvider,
) : BaseDashboardViewModel<ChildRoleState>(
    expectedRole = UserRole.CHILD,
    authRepository = authRepository,
    transactionRepository = transactionRepository,
    choreRepository = choreRepository,
    rewardRepository = rewardRepository,
    observeConnectivityUseCase = observeConnectivityUseCase,
    connectivityRepository = connectivityRepository,
    choreGenerationUseCase = choreGenerationUseCase,
    appPreferences = appPreferences,
    hardwareAvailabilityRepository = hardwareAvailabilityRepository,
    filterChoresForUser = filterChoresForUser,
    pendingCounts = pendingCounts,
    syncFamily = syncFamily,
    logger = logger,
    timeProvider = timeProvider,
) {

    private val storeHandler = ChildStoreHandler(
        rewardRepository = rewardRepository,
        logger = logger,
        scope = { viewModelScope },
        current = { currentSuccess() },
        update = { change -> updateRole(change) },
        showMessage = { _events.send(DashboardEvent.ShowMessage(it)) },
        resync = { syncAfterChange(it) },
    )

    init {
        startDashboard()
    }

    override fun initialRole(user: User, familyMembers: List<User>, previous: ChildRoleState?): ChildRoleState =
        previous ?: ChildRoleState()

    override fun defaultTab(): DashboardTabRoute = ChildTodayRoute

    override fun isTabAllowed(tab: DashboardTabRoute): Boolean = tab is ChildTabRoute

    override fun onCameraCancelled() {
        updateRole { it.copy(photoProofChoreId = null) }
    }

    override fun handleChildAction(action: ChildDashboardAction) {
        when (action) {
            is StoreAction -> storeHandler.handle(action)
            is DashboardAction.RequestApproval -> requestApproval(action.choreId)
            is DashboardAction.StartPhotoProofCapture -> {
                // A tap while a request is open keeps the first chore as the proof target.
                if (requestCameraPermission()) updateRole { it.copy(photoProofChoreId = action.choreId) }
            }
            is DashboardAction.OnPhotoProofCaptured -> uploadPhotoProof(action.choreId, action.imageBytes)
        }
    }

    private fun uploadPhotoProof(choreId: String, imageBytes: ByteArray) {
        val user = currentSuccess()?.shared?.user ?: return
        viewModelScope.launch {
            updateShared { it.copy(showCameraCapture = false) }
            updateRole { it.copy(isUploadingProof = true) }
            choreRepository.uploadPhotoProof(
                familyId = user.familyId,
                choreId = choreId,
                fileName = "proof_${choreId}_${timeProvider.now()}.jpg",
                photoBytes = imageBytes
            ).onSuccess {
                updateRole { it.copy(isUploadingProof = false, photoProofChoreId = null) }
                requestApproval(choreId) // Auto-submit after proof is captured
            }.onFailure { error ->
                logger.e { "Failed to upload photo proof: $error" }
                updateRole { it.copy(isUploadingProof = false, photoProofChoreId = null) }
                val message = when (error) {
                    DataError.Network.OUTSIDE_TIME_WINDOW -> Res.string.chore_submit_outside_window
                    DataError.Network.PAYLOAD_TOO_LARGE -> Res.string.proof_too_large
                    else -> Res.string.proof_upload_failed
                }
                _events.send(DashboardEvent.ShowMessage(UiText.StringResource(message)))
            }
        }
    }

    private fun requestApproval(choreId: String) {
        val user = currentSuccess()?.shared?.user ?: return
        viewModelScope.launch {
            choreRepository.updateChoreStatus(
                familyId = user.familyId,
                choreId = choreId,
                newStatus = ChoreStatus.PENDING_APPROVAL,
                adminId = user.id
            ).onSuccess {
                syncAfterChange(user.familyId)
            }.onFailure { error ->
                reportChoreUpdateFailure("submit", error)
            }
        }
    }
}
