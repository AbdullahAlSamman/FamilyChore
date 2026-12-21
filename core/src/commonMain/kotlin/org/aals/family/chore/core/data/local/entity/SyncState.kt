package org.aals.family.chore.core.data.local.entity

/** Whether a Room row reached the server; stored by name, offline mode always writes [SYNCED]. */
enum class SyncState {
    /** The server has this row as stored. */
    SYNCED,

    /** Created here; the create is not confirmed yet. */
    PENDING_CREATE,

    /** On the server, but a local status change has not reached it yet. */
    PENDING_UPDATE,
}
