package org.aals.family.chore.core.domain.model

/** The signed-in user with the server token that acts for them. */
data class UserSession(val token: String, val userId: String) {
    /** Never prints the token. */
    override fun toString(): String = "UserSession(userId=$userId)"
}
