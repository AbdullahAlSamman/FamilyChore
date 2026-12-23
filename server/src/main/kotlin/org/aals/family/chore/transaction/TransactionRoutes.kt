package org.aals.family.chore.transaction

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.auth.authenticate
import org.aals.family.chore.auth.AUTH_BEARER
import org.aals.family.chore.auth.requireParent
import org.aals.family.chore.auth.requireOwnerOrParent
import org.aals.family.chore.auth.requireSession
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.domain.repository.BehaviorRepository
import org.aals.family.chore.domain.repository.FamilyRepository
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.aals.family.chore.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import org.aals.family.chore.core.domain.validation.IdValidator
import org.aals.family.chore.validation.validateIdFields
import co.touchlab.kermit.Logger

fun Route.transactionRoutes(
    transactionRepository: TransactionRepository,
    familyRepository: FamilyRepository,
    behaviorRepository: BehaviorRepository,
    sessionManager: ChoreSessionManager,
    clock: () -> Long = System::currentTimeMillis,
) = authenticate(AUTH_BEARER) {
    route("/{familyId}/transactions") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireSession(familyId) ?: return@get
            // The app asks without a userId; a child then gets their own entries.
            val userId = call.request.queryParameters["userId"] ?: caller.userId.takeIf { caller.role != UserRole.PARENT }
            if (userId != null) call.requireOwnerOrParent(caller, userId) ?: return@get

            val transactions = if (userId != null) {
                transactionRepository.getTransactionsForUser(userId, familyId)
            } else {
                transactionRepository.getTransactionsForFamily(familyId)
            }
            
            call.respond(transactions)
        }
        
        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            // Points change only through a parent; no deduction or bonus without one.
            val caller = call.requireParent(familyId) ?: return@post
            val transaction = call.receive<Transaction>()
            if (transaction.familyId != familyId) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("familyId in body does not match path"))
            }
            // Ids must fit the varchar(50) columns; otherwise the insert fails with 500.
            val idErrors = validateIdFields(
                required = mapOf(
                    "id" to transaction.id,
                    "familyId" to transaction.familyId,
                    "userId" to transaction.userId
                ),
                optional = mapOf(
                    "adminId" to transaction.adminId,
                    "behaviorId" to transaction.behaviorId,
                    "revertsId" to transaction.revertsId
                )
            )
            // A 500 instead of 400 would keep the entry queued in the app and block those behind it.
            val entryErrors = BehaviorValidator.validateEntry(transaction)
                .map { (field, error) -> ValidationErrorDto(field, error.toString(), "Invalid $field") }
            val errors = idErrors + entryErrors
            if (errors.isNotEmpty()) {
                // The id is client input and over the limit here: log a bounded prefix and its length, not all of it.
                Logger.w {
                    "Rejected transaction ${transaction.id.take(IdValidator.MAX_LENGTH)}… (${transaction.id.length} chars) " +
                        "for family $familyId: ${errors.joinToString { "${it.field}=${it.errorCode}" }}"
                }
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Validation failed", validationErrors = errors)
                )
            }
            if (familyRepository.getUser(transaction.userId)?.familyId != familyId) {
                Logger.w { "Rejected transaction ${transaction.id} for family $familyId: user ${transaction.userId} is not in the family" }
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse(
                        "Validation failed",
                        validationErrors = listOf(ValidationErrorDto("userId", "NOT_IN_FAMILY", "User is not in this family"))
                    )
                )
            }
            val behaviorId = transaction.behaviorId
            if (behaviorId != null && !behaviorRepository.belongsToFamily(behaviorId, familyId)) {
                Logger.w { "Rejected transaction ${transaction.id} for family $familyId: behavior $behaviorId is not in the family" }
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse(
                        "Validation failed",
                        validationErrors = listOf(ValidationErrorDto("behaviorId", "NOT_IN_FAMILY", "Behavior is not in this family"))
                    )
                )
            }
            // Idempotent: a retry with the same id gets 200 without a second points change.
            // The approving parent is the caller and the time is the server's, never what the body says.
            when (transactionRepository.addTransaction(transaction.copy(adminId = caller.userId, timestamp = clock()))) {
                AddTransactionResult.Created -> {
                    sessionManager.broadcastLedgerChange(familyId)
                    call.respond(HttpStatusCode.Created)
                }
                AddTransactionResult.AlreadyRecorded -> call.respond(HttpStatusCode.OK)
                AddTransactionResult.NoSuchDeduction -> call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse(
                        "Validation failed",
                        validationErrors = listOf(ValidationErrorDto("revertsId", "NO_SUCH_DEDUCTION", "No matching deduction"))
                    )
                )
                AddTransactionResult.IdInUse ->
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Transaction id already in use"))
            }
        }
    }
}
