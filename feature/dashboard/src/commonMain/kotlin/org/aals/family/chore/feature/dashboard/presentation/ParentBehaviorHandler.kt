package org.aals.family.chore.feature.dashboard.presentation

import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_changed_error
import familychore.core.generated.resources.behavior_gone_error
import familychore.core.generated.resources.behavior_points_given
import familychore.core.generated.resources.behavior_remove_failed_error
import familychore.core.generated.resources.behavior_save_failed_error
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.BehaviorListStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.behaviorTransaction
import org.aals.family.chore.core.domain.usecase.giveBackTransaction
import org.aals.family.chore.core.domain.usecase.isBehaviorDeduction
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.dashboard.presentation.components.behaviorName
import org.aals.family.chore.feature.dashboard.presentation.components.signedPoints
import kotlin.math.abs

/** The Behavior tab's part of [ParentDashboardViewModel]: points for a child and the family's behavior list. */
internal class ParentBehaviorHandler(
    private val behaviorRepository: BehaviorRepository,
    private val transactionRepository: TransactionRepository,
    private val timeProvider: TimeProvider,
    private val logger: Logger,
    private val scope: () -> CoroutineScope,
    private val current: () -> DashboardState.Success<ParentRoleState>?,
    private val update: ((ParentRoleState) -> ParentRoleState) -> Unit,
    private val showMessage: suspend (UiText) -> Unit,
) {
    fun handle(action: BehaviorAction) {
        when (action) {
            is BehaviorAction.SelectChild -> update { it.copy(behaviorChildId = action.userId) }
            BehaviorAction.ToggleManaging -> update { it.copy(isManagingBehaviors = !it.isManagingBehaviors) }
            BehaviorAction.ReloadList -> current()?.shared?.user?.familyId?.let { scope().launch { sync(it) } }
            BehaviorAction.DismissDialog -> update {
                if (it.behaviorDialog.isSaving) it else it.copy(behaviorDialog = BehaviorDialogState.Closed)
            }
            is BehaviorAction.OpenGive -> selectedChild()?.let { open(BehaviorDialogState.Give(it, action.item)) }
            is BehaviorAction.OpenGiveBack -> openGiveBack(action.deductionId)
            is BehaviorAction.OnCommentChange -> changeComment(action.comment)
            BehaviorAction.ConfirmGive -> give()
            BehaviorAction.ConfirmGiveBack -> giveBack()
            BehaviorAction.OpenAdd -> open(BehaviorDialogState.Edit(id = randomUUID()))
            is BehaviorAction.OpenEdit -> open(
                BehaviorDialogState.Edit(
                    id = action.item.id,
                    stored = action.item,
                    isPositive = action.item.isPositive,
                    points = abs(action.item.points).toString()
                )
            )
            is BehaviorAction.OpenRemove -> open(BehaviorDialogState.Remove(action.item))
            is BehaviorAction.OnNameChange -> changeForm {
                it.copy(name = action.name, nameError = BehaviorValidator.validateName(action.name)?.toUiText())
            }
            is BehaviorAction.OnKindChange -> changeForm { it.copy(isPositive = action.isPositive) }
            is BehaviorAction.OnPointsChange -> changeForm {
                it.copy(points = action.points, pointsError = BehaviorValidator.validatePoints(action.points)?.toUiText())
            }
            BehaviorAction.SaveBehavior -> saveBehavior()
            BehaviorAction.ConfirmRemove -> removeBehavior()
        }
    }

    /** Keeps the choice; with several children the parent has to choose, so points never go to the wrong one. */
    fun selectChild(previousId: String?, familyMembers: List<User>): String? {
        // An empty list means the members could not be loaded: keep the choice.
        if (familyMembers.isEmpty()) return previousId
        val children = familyMembers.filter { it.role == UserRole.CHILD }
        return (children.find { it.id == previousId } ?: children.singleOrNull())?.id
    }

    suspend fun sync(familyId: String) {
        behaviorRepository.syncBehaviors(familyId).onFailure { logger.w { "Behavior list not refreshed: $it" } }
    }

    /** So the tab shows the list or "Try again", also when a full sync stopped before the behaviors. */
    suspend fun syncIfNeverTried(familyId: String) {
        if (behaviorRepository.getListStatus(familyId).first() == BehaviorListStatus.NOT_LOADED) sync(familyId)
    }

    private fun member(userId: String?): User? = current()?.shared?.familyMembers?.find { it.id == userId }

    private fun selectedChild(): User? = member(current()?.role?.behaviorChildId)

    private fun open(dialog: BehaviorDialogState) = update {
        if (it.behaviorDialog is BehaviorDialogState.Closed) it.copy(behaviorDialog = dialog) else it
    }

    private fun isGivenBack(deduction: Transaction): Boolean =
        current()?.shared?.transactions.orEmpty().any { it.revertsId == deduction.id }

    private fun openGiveBack(deductionId: String) {
        val deduction = current()?.shared?.transactions?.find { it.id == deductionId } ?: return
        val child = member(deduction.userId) ?: return
        if (deduction.isBehaviorDeduction && !isGivenBack(deduction)) open(BehaviorDialogState.GiveBack(child, deduction))
    }

    private fun changeComment(comment: String) = update {
        val error = BehaviorValidator.validateComment(comment.trim())?.toUiText()
        when (val dialog = it.behaviorDialog) {
            is BehaviorDialogState.Give -> it.copy(behaviorDialog = dialog.copy(comment = comment, commentError = error))
            is BehaviorDialogState.GiveBack -> it.copy(behaviorDialog = dialog.copy(comment = comment, commentError = error))
            else -> it
        }
    }

    private fun give() {
        val success = current() ?: return
        val dialog = success.role.behaviorDialog as? BehaviorDialogState.Give ?: return
        if (dialog.isSaving || dialog.commentError != null) return
        // Set before the launch, so a double tap gives the points once.
        update { it.copy(behaviorDialog = dialog.copy(isSaving = true)) }
        record(behaviorTransaction(dialog.item, dialog.child.id, success.shared.user.id, dialog.comment, timeProvider.now()), dialog.child)
    }

    private fun giveBack() {
        val success = current() ?: return
        val dialog = success.role.behaviorDialog as? BehaviorDialogState.GiveBack ?: return
        if (dialog.isSaving || dialog.commentError != null) return
        val entry = giveBackTransaction(dialog.deduction, success.shared.user.id, dialog.comment, timeProvider.now())
        if (entry == null || isGivenBack(dialog.deduction)) {
            // Another parent was faster.
            update { it.copy(behaviorDialog = BehaviorDialogState.Closed) }
            return
        }
        update { it.copy(behaviorDialog = dialog.copy(isSaving = true)) }
        record(entry, dialog.child)
    }

    private fun record(entry: Transaction, child: User) {
        scope().launch {
            val result = transactionRepository.addTransaction(entry)
            update { it.copy(behaviorDialog = BehaviorDialogState.Closed) }
            result
                .onSuccess {
                    showMessage(UiText.StringResource(Res.string.behavior_points_given, arrayOf(signedPoints(entry.amount), child.nickname)))
                }
                // The user is told through refusedChanges.
                .onFailure { logger.e { "Behavior points ${entry.id} refused: $it" } }
        }
    }

    private fun changeForm(change: (BehaviorDialogState.Edit) -> BehaviorDialogState.Edit) = update {
        val form = it.behaviorDialog as? BehaviorDialogState.Edit
        if (form == null || form.isSaving) it else it.copy(behaviorDialog = change(form).copy(saveError = null))
    }

    private fun saveBehavior() {
        val success = current() ?: return
        val open = success.role.behaviorDialog as? BehaviorDialogState.Edit ?: return
        if (open.isSaving) return
        val name = (open.name ?: open.stored?.name).orEmpty().trim()
        val form = open.copy(
            nameError = BehaviorValidator.validateName(name)?.toUiText(),
            pointsError = BehaviorValidator.validatePoints(open.points)?.toUiText(),
            saveError = null
        )
        val points = form.points.trim().toIntOrNull()
        if (form.nameError != null || form.pointsError != null || points == null) {
            update { it.copy(behaviorDialog = form) }
            return
        }
        val item = BehaviorItem(
            id = form.id,
            familyId = success.shared.user.familyId,
            name = name,
            points = if (form.isPositive) points else -points,
            createdAt = form.stored?.createdAt ?: timeProvider.now()
        )
        update { it.copy(behaviorDialog = form.copy(isSaving = true)) }
        scope().launch {
            val seen = form.stored
            val result = if (seen == null) behaviorRepository.addBehavior(item) else behaviorRepository.updateBehavior(item, seen)
            result
                .onSuccess { update { it.copy(behaviorDialog = BehaviorDialogState.Closed) } }
                .onFailure { error ->
                    logger.e { "Behavior ${item.id} not saved: $error" }
                    val failed = when (error) {
                        DataError.Network.CONFLICT -> showOtherChange(form, item.familyId)
                        DataError.Network.NOT_FOUND -> form.copy(saveError = UiText.StringResource(Res.string.behavior_gone_error))
                        else -> form.copy(saveError = UiText.StringResource(Res.string.behavior_save_failed_error))
                    }
                    update { it.copy(behaviorDialog = failed) }
                    if (error == DataError.Network.NOT_FOUND) sync(item.familyId)
                }
        }
    }

    /** The form over the values another parent saved meanwhile. What was typed stays, so saving again is a choice. */
    private suspend fun showOtherChange(form: BehaviorDialogState.Edit, familyId: String): BehaviorDialogState.Edit {
        if (behaviorRepository.syncBehaviors(familyId) is Result.Error) {
            return form.copy(saveError = UiText.StringResource(Res.string.behavior_save_failed_error))
        }
        val saved = behaviorRepository.getBehaviors(familyId).first().find { it.id == form.id }
            ?: return form.copy(saveError = UiText.StringResource(Res.string.behavior_gone_error))
        val seen = form.stored
        val hasOwnPoints = seen == null || form.isPositive != seen.isPositive || form.points.trim().toIntOrNull() != abs(seen.points)
        return form.copy(
            stored = saved,
            isPositive = if (hasOwnPoints) form.isPositive else saved.isPositive,
            points = if (hasOwnPoints) form.points else abs(saved.points).toString(),
            saveError = UiText.StringResource(Res.string.behavior_changed_error, arrayOf(behaviorName(saved.name), signedPoints(saved.points)))
        )
    }

    private fun removeBehavior() {
        val success = current() ?: return
        val dialog = success.role.behaviorDialog as? BehaviorDialogState.Remove ?: return
        if (dialog.isSaving) return
        update { it.copy(behaviorDialog = dialog.copy(isSaving = true, saveError = null)) }
        scope().launch {
            behaviorRepository.removeBehavior(success.shared.user.familyId, dialog.item.id)
                .onSuccess { update { it.copy(behaviorDialog = BehaviorDialogState.Closed) } }
                .onFailure { error ->
                    logger.e { "Behavior ${dialog.item.id} not removed: $error" }
                    update {
                        it.copy(behaviorDialog = dialog.copy(saveError = UiText.StringResource(Res.string.behavior_remove_failed_error)))
                    }
                }
        }
    }
}
