package org.aals.family.chore.core.domain.model

/** Whether an empty saved list (behaviors, rewards) means that the family has none. */
enum class ListStatus {
    /** Nothing known yet from the server. */
    NOT_LOADED,

    /** The last pull failed and none worked before. */
    FAILED,

    /** Pulled at least once, or single-device mode. */
    LOADED
}
