package org.aals.family.chore.core.domain.model

/** Whether an empty saved behavior list means that the family has no behaviors. */
enum class BehaviorListStatus {
    /** Nothing known yet from the server. */
    NOT_LOADED,

    /** The last pull failed and none worked before. */
    FAILED,

    /** Pulled at least once, or single-device mode. */
    LOADED
}
