package org.aals.family.chore.core.presentation.permissions

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Holds the callback of the request in flight. It is remembered, so the manager (which writes it) and the
 * launcher result (which reads it) share one instance across recompositions. A plain local `var` was a new
 * instance per recomposition, so the result read a null callback and the grant was dropped (T44).
 */
private class PendingPermissionCallback {
    var onResult: ((Boolean) -> Unit)? = null
}

@Composable
actual fun rememberCameraPermissionManager(): CameraPermissionManager {
    val pending = remember { PendingPermissionCallback() }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            val callback = pending.onResult
            pending.onResult = null
            callback?.invoke(granted)
        }
    )

    return remember(launcher, pending) {
        object : CameraPermissionManager {
            override fun requestPermission(onResult: (Boolean) -> Unit) {
                pending.onResult = onResult
                // RequestPermission returns true at once, without a dialog, when the permission is already granted.
                launcher.launch(Manifest.permission.CAMERA)
            }
        }
    }
}
