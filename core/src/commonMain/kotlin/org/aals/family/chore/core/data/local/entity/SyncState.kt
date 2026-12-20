package org.aals.family.chore.core.data.local.entity

/**
 * Whether a Room row has reached the server (T51 pending sync). Stored by name in `syncState`.
 * Only multi-device mode queues rows; offline (single device) mode writes [SYNCED] and never pushes.
 */
enum class SyncState {
    /** The server has this row as it is stored here. */
    SYNCED,

    /** Created on this device; the server has not confirmed the create yet. */
    PENDING_CREATE,

    /** The server has the row, but a status change made on this device has not reached it yet. */
    PENDING_UPDATE,
}
