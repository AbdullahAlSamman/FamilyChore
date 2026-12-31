package org.aals.family.chore.core.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.camera_btn_switch
import org.jetbrains.compose.resources.stringResource

/**
 * A platform-specific container that renders the live camera preview.
 *
 * This must be a `@Composable` because it participates in the Compose UI tree
 * to display the camera feed (e.g., embedding an Android `PreviewView` or an
 * iOS `UIViewController` directly into the composition).
 *
 * Opens the [initialFacing] camera; a button switches if the device has both.
 */
@Composable
expect fun CameraCaptureView(
    initialFacing: CameraFacing,
    onImageCaptured: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
)

enum class CameraFacing {
    FRONT, BACK;

    fun other(): CameraFacing = if (this == FRONT) BACK else FRONT
}

/** The camera to open: the [wanted] one, else the one the device has; null without a camera. */
internal fun cameraToOpen(wanted: CameraFacing, available: Set<CameraFacing>): CameraFacing? =
    wanted.takeIf { it in available } ?: available.firstOrNull()

@Composable
internal fun SwitchCameraButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // On a dark disc, as the scene behind it can be as white as the icon.
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape),
        enabled = enabled
    ) {
        Icon(
            Icons.Default.Cameraswitch,
            contentDescription = stringResource(Res.string.camera_btn_switch),
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.38f)
        )
    }
}
