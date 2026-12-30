package org.aals.family.chore.core.domain.model

import kotlinx.serialization.Serializable

/** What became of a pairing code. */
@Serializable
enum class InviteStatus {
    ACTIVE,

    /** A device joined with it. */
    USED,

    /** Too old, or not known to the server (any more). */
    EXPIRED
}
