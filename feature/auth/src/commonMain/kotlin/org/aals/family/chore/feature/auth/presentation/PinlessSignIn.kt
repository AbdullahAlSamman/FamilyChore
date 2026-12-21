package org.aals.family.chore.feature.auth.presentation

import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

/** Outcome of signing in a child the device believes has no PIN. */
internal sealed interface PinlessSignIn {
    data object SignedIn : PinlessSignIn
    /** The server refused (403): a PIN was set since the device's copy was saved. */
    data object PinRequired : PinlessSignIn
    data class Failed(val error: DataError.Network) : PinlessSignIn
}

internal suspend fun AuthRepository.signInWithoutPin(userId: String): PinlessSignIn =
    when (val result = selectUser(userId)) {
        is Result.Success -> PinlessSignIn.SignedIn
        is Result.Error ->
            if (result.error == DataError.Network.FORBIDDEN) PinlessSignIn.PinRequired else PinlessSignIn.Failed(result.error)
    }
