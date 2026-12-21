package org.aals.family.chore.core.presentation.permissions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import org.aals.family.chore.core.presentation.camera.CameraAccess
import org.aals.family.chore.core.presentation.camera.cameraAccessFor
import org.aals.family.chore.core.presentation.camera.onMain
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType

/**
 * Real camera authorization: granted or denied/restricted answer at once, not-determined shows the system dialog.
 * The dialog text is `NSCameraUsageDescription` (Info.plist, EN/AR `InfoPlist.strings`); without it iOS aborts the app.
 */
@Composable
actual fun rememberCameraPermissionManager(): CameraPermissionManager = remember {
    object : CameraPermissionManager {
        override fun requestPermission(onResult: (Boolean) -> Unit) {
            when (cameraAccessFor(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo))) {
                CameraAccess.GRANTED -> onResult(true)
                CameraAccess.DENIED -> onResult(false)
                CameraAccess.ASK -> AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    onMain { onResult(granted) }
                }
            }
        }
    }
}
