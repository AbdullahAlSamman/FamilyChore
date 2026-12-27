package org.aals.family.chore.core.domain.model

import org.aals.family.chore.core.domain.util.DataError

/** Outcome of asking the server for the session of a user signed in from saved data. */
sealed interface SessionRenewal {
    data object Renewed : SessionRenewal
    /** There is a session already, or no one is signed in any more. */
    data object NotNeeded : SessionRenewal
    /** The server refused the saved sign-in, or it is no longer in memory; asking again is pointless. */
    data object SignInNeeded : SessionRenewal
    /** No decision by the server; ask again later. */
    data class Postponed(val error: DataError.Network) : SessionRenewal
}
