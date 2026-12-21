package org.aals.family.chore.core.data.local.entity

/** Whether a Room row reached the server (T51), stored by name in `syncState`; offline mode always writes [SYNCED]. */
enum class SyncState {
    /** The server has this row as it is stored here. */
    SYNCED,

    /** Created on this device; the server has not confirmed the create yet. */
    PENDING_CREATE,

    /** The server has the row, but a status change made on this device has not reached it yet. */
    PENDING_UPDATE,
}
