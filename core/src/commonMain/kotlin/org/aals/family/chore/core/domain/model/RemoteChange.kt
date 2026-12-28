package org.aals.family.chore.core.domain.model

/** What another device changed, as announced by the server. */
sealed interface RemoteChange {
    /** The server announces changes from now on; earlier ones still have to be pulled. */
    data object Subscribed : RemoteChange

    /** A chore changed; it is already saved on this device. */
    data object Chore : RemoteChange

    /** The points ledger changed; the transactions still have to be pulled. */
    data object Ledger : RemoteChange

    /** The behavior list changed; it still has to be pulled. */
    data object Behaviors : RemoteChange

    /** A reward or a request for one changed; they still have to be pulled. */
    data object Rewards : RemoteChange

    /** A member was added or changed; the members still have to be pulled. */
    data object Members : RemoteChange
}
