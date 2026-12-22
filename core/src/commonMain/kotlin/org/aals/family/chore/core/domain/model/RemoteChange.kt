package org.aals.family.chore.core.domain.model

/** What another device changed, as announced by the server. */
sealed interface RemoteChange {
    /** A chore changed; it is already saved on this device. */
    data object Chore : RemoteChange

    /** The points ledger changed; the transactions still have to be pulled. */
    data object Ledger : RemoteChange
}
