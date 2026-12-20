package org.aals.family.chore.transaction

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.aals.family.chore.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.validation.IdValidator
import org.aals.family.chore.validation.validateIdFields
import co.touchlab.kermit.Logger

fun Route.transactionRoutes(transactionRepository: TransactionRepository) {
    route("/{familyId}/transactions") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val userId = call.request.queryParameters["userId"]
            
            val transactions = if (userId != null) {
                transactionRepository.getTransactionsForUser(userId, familyId)
            } else {
                transactionRepository.getTransactionsForFamily(familyId)
            }
            
            call.respond(transactions)
        }
        
        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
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
                optional = mapOf("adminId" to transaction.adminId)
            )
            if (idErrors.isNotEmpty()) {
                // The id is client input and over the limit here: log a bounded prefix and its length, not all of it.
                Logger.w {
                    "Rejected transaction ${transaction.id.take(IdValidator.MAX_LENGTH)}… (${transaction.id.length} chars) " +
                        "for family $familyId: ${idErrors.joinToString { "${it.field}=${it.errorCode}" }}"
                }
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Validation failed", validationErrors = idErrors)
                )
            }
            // Idempotent create: a retried request with the same id is answered 200 without a second points change.
            when (transactionRepository.addTransaction(transaction)) {
                AddTransactionResult.Created -> call.respond(HttpStatusCode.Created)
                AddTransactionResult.AlreadyRecorded -> call.respond(HttpStatusCode.OK)
                AddTransactionResult.IdInUse ->
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Transaction id already in use"))
            }
        }
    }
}
