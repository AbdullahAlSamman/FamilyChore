package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.util.DataError

/** Result of sending one queued change to the server. */
internal sealed interface PushOutcome {
    /** The server has it now. */
    data object Pushed : PushOutcome

    /** No connection or 5xx: maybe applied, stays queued. */
    data object Queued : PushOutcome

    /** Held until a queued chore status is confirmed. */
    data object Waiting : PushOutcome

    /** Dropped unsent: the chore status it waited for did not happen. */
    data object Cancelled : PushOutcome

    /** Refused for good; never resent. */
    data class Refused(val error: DataError) : PushOutcome
}

/** The server refused, so resending cannot succeed; no connection or 5xx may have been applied. */
internal fun DataError.isServerRejection(): Boolean = this in setOf(
    DataError.Network.BAD_REQUEST,
    DataError.Network.CONFLICT,
    DataError.Network.NOT_FOUND,
    DataError.Network.FORBIDDEN,
    DataError.Network.VALIDATION_ERROR
)
