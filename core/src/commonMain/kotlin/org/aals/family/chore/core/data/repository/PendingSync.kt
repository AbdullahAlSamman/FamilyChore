package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.util.DataError

/** Result of sending one queued change to the server (T51 pending sync). */
internal sealed interface PushOutcome {
    /** The server has it now. */
    data object Pushed : PushOutcome

    /** No connection or 5xx: the server may or may not have it, so it stays queued for the next sync. */
    data object Queued : PushOutcome

    /** Not sent yet on purpose: it waits for another queued change (a chore status) to be confirmed first. */
    data object Waiting : PushOutcome

    /** Dropped without asking the server: what it depended on did not happen (e.g. the approval was refused). */
    data object Cancelled : PushOutcome

    /** The server refused it for good; it will not be sent again. */
    data class Refused(val error: DataError) : PushOutcome
}

/**
 * Errors where the server answered and refused the change, so sending it again cannot succeed.
 * Everything else (no connection, timeouts, 5xx, unknown) is ambiguous: the server may already have applied it.
 */
internal fun DataError.isServerRejection(): Boolean = this in setOf(
    DataError.Network.BAD_REQUEST,
    DataError.Network.CONFLICT,
    DataError.Network.NOT_FOUND,
    DataError.Network.FORBIDDEN,
    DataError.Network.VALIDATION_ERROR
)
