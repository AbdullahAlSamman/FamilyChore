package org.aals.family.chore.core.presentation.permissions

import androidx.compose.runtime.Composable

/**
 * A controller for handling camera permissions.
 */
interface CameraPermissionManager {
    /**
     * Request camera permission. The [onResult] callback will be invoked with `true` if granted, `false` otherwise.
     */
    fun requestPermission(onResult: (Boolean) -> Unit)
}

/**
 * Creates and remembers a [CameraPermissionManager] for the current platform.
 *
 * Call [CameraPermissionManager.requestPermission] from a `LaunchedEffect` keyed on the ViewModel's request
 * counter, never directly during composition (that would launch a request on every recomposition). The
 * ViewModel resets the counter to 0 once the result arrives, so re-entering composition does not ask again.
 */
@Composable
expect fun rememberCameraPermissionManager(): CameraPermissionManager
