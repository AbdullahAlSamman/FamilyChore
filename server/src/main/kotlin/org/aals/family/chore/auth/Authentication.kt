package org.aals.family.chore.auth

import co.touchlab.kermit.Logger
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.domain.repository.AuthTokenRepository
import org.aals.family.chore.domain.repository.FamilyRepository
import org.aals.family.chore.domain.repository.StoredToken

/** Name of the bearer provider; wrap protected routes in `authenticate(AUTH_BEARER) { }`. */
const val AUTH_BEARER = "bearer"

/** Who is calling, resolved from the bearer token. */
sealed interface CallerPrincipal {
    val familyId: String

    /** A paired device with no user signed in: may only list members and start a session, not read family data. */
    data class Device(override val familyId: String) : CallerPrincipal

    /** A signed-in user; [role] comes from the user row, so a role change applies at once. */
    data class User(val userId: String, override val familyId: String, val role: UserRole) : CallerPrincipal
}

fun Application.configureAuthentication(tokens: AuthTokenRepository, families: FamilyRepository) {
    install(Authentication) {
        bearer(AUTH_BEARER) {
            authenticate { credential ->
                val principal = when (val stored = tokens.resolve(credential.token)) {
                    is StoredToken.Device -> families.getFamily(stored.familyId)?.let { CallerPrincipal.Device(it.id) }
                    is StoredToken.Session -> families.getUser(stored.userId)
                        ?.takeIf { it.familyId == stored.familyId }
                        ?.let { CallerPrincipal.User(it.id, it.familyId, it.role) }
                    null -> null
                }
                if (principal == null) {
                    // Never log the token itself.
                    Logger.w { "Rejected unknown, revoked or orphaned token on ${request.httpMethod.value} ${request.path()}" }
                }
                principal
            }
        }
    }
}

/** The caller when it belongs to [familyId] (device or user); otherwise responds 401/403 and returns null. */
suspend fun ApplicationCall.requireFamilyMember(familyId: String): CallerPrincipal? {
    val caller = principal<CallerPrincipal>() ?: return deny(HttpStatusCode.Unauthorized, "no principal")
    if (caller.familyId != familyId) return deny(HttpStatusCode.Forbidden, "caller of family ${caller.familyId} asked for family $familyId")
    return caller
}

/** A signed-in user of [familyId]; a device credential alone gets 403. */
suspend fun ApplicationCall.requireSession(familyId: String): CallerPrincipal.User? {
    val caller = requireFamilyMember(familyId) ?: return null
    return caller as? CallerPrincipal.User ?: deny(HttpStatusCode.Forbidden, "device credential without a user session")
}

/** A signed-in parent of [familyId]; children and devices get 403. */
suspend fun ApplicationCall.requireParent(familyId: String): CallerPrincipal.User? {
    val caller = requireSession(familyId) ?: return null
    if (caller.role != UserRole.PARENT) return deny(HttpStatusCode.Forbidden, "user ${caller.userId} is not a parent")
    return caller
}

/** For data of [ownerId]: a child gets only their own, a parent the whole family's; otherwise 403. */
suspend fun ApplicationCall.requireOwnerOrParent(caller: CallerPrincipal.User, ownerId: String): CallerPrincipal.User? =
    if (caller.role == UserRole.PARENT || caller.userId == ownerId) caller
    else deny(HttpStatusCode.Forbidden, "child ${caller.userId} asked for data of $ownerId")

private suspend fun ApplicationCall.deny(status: HttpStatusCode, reason: String): Nothing? {
    Logger.w { "Denied ${request.httpMethod.value} ${request.path()} ($status): $reason" }
    respond(status, ErrorResponse(if (status == HttpStatusCode.Unauthorized) "Not signed in" else "Not allowed"))
    return null
}
