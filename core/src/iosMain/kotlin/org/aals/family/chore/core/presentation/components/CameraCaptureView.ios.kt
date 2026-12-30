package org.aals.family.chore.core.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.camera_error_no_camera
import familychore.core.generated.resources.cancel
import kotlinx.cinterop.ExperimentalForeignApi
import org.aals.family.chore.core.presentation.camera.CameraPreviewView
import org.aals.family.chore.core.presentation.camera.CameraSessionRunner
import org.aals.family.chore.core.presentation.camera.builtInCamera
import org.aals.family.chore.core.presentation.camera.cameraDevice
import org.aals.family.chore.core.presentation.camera.onMain
import org.aals.family.chore.core.domain.util.toByteArray
import org.jetbrains.compose.resources.stringResource
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePosition
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVVideoCodecKey
import platform.AVFoundation.AVVideoCodecTypeJPEG
import platform.AVFoundation.fileDataRepresentation
import platform.Foundation.NSError
import platform.darwin.NSObject

/**
 * Live preview + still capture with AVFoundation (one session; switching the camera swaps its input). Photos are forced to JPEG:
 * the proof/picture upload names files `.jpg` and the server serves them as `image/jpeg` (devices default to HEIC).
 * Without a camera (simulator) it shows the unsupported text; the dashboard hides camera entry points then
 * (`hasCamera()` is false).
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun CameraCaptureView(
    initialFacing: CameraFacing,
    onImageCaptured: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier
) {
    val available = remember { CameraFacing.entries.filter { builtInCamera(it.position()) != null }.toSet() }
    var facing by remember { mutableStateOf(cameraToOpen(initialFacing, available) ?: initialFacing) }
    val capture = remember { cameraDevice(facing.position())?.let(::PhotoCapture) }

    Box(modifier = modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (capture == null) {
            Text(stringResource(Res.string.camera_error_no_camera), color = Color.White)
        } else {
            DisposableEffect(capture) {
                capture.runner.start()
                onDispose { capture.runner.stop() }
            }
            UIKitView(
                factory = { CameraPreviewView(capture.runner.session) },
                modifier = Modifier.fillMaxSize()
            )
            IconButton(
                onClick = { capture.takePhoto(onImageCaptured) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(32.dp)
                    .size(64.dp)
                    .background(Color.White.copy(alpha = 0.5f), CircleShape)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.Black)
            }
        }

        if (capture != null && available.size > 1) {
            SwitchCameraButton(
                onClick = {
                    val next = facing.other()
                    if (builtInCamera(next.position())?.let(capture::switchTo) == true) facing = next
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
            )
        }

        IconButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
        ) {
            Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.cancel), tint = Color.White)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class PhotoCapture(device: AVCaptureDevice) {
    val runner = CameraSessionRunner()
    private val output = AVCapturePhotoOutput()

    /** Held until the callback: AVFoundation keeps only a weak reference to the delegate. */
    private var delegate: PhotoDelegate? = null
    private var isSwitching = false

    init {
        val session = runner.session
        session.beginConfiguration()
        if (session.canSetSessionPreset(AVCaptureSessionPresetPhoto)) session.sessionPreset = AVCaptureSessionPresetPhoto
        val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
        if (input != null && session.canAddInput(input)) session.addInput(input) else Logger.e { "Camera input unavailable" }
        if (session.canAddOutput(output)) session.addOutput(output) else Logger.e { "Photo output unavailable" }
        session.commitConfiguration()
    }

    /** False while a photo is taken or a switch is under way. */
    fun switchTo(device: AVCaptureDevice): Boolean {
        if (delegate != null || isSwitching) return false
        val next = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null) ?: return false
        isSwitching = true
        runner.configure {
            val current = inputs.filterIsInstance<AVCaptureDeviceInput>()
            current.forEach(::removeInput)
            if (canAddInput(next)) {
                addInput(next)
            } else {
                Logger.e { "Camera input unavailable" }
                current.forEach(::addInput)
            }
        }
        runner.afterChanges { isSwitching = false }
        return true
    }

    fun takePhoto(onImageCaptured: (ByteArray) -> Unit) {
        if (delegate != null || isSwitching) return // one capture at a time; without an input it would crash
        val settings = AVCapturePhotoSettings.photoSettingsWithFormat(mapOf<Any?, Any?>(AVVideoCodecKey to AVVideoCodecTypeJPEG))
        val callback = PhotoDelegate { bytes ->
            onMain {
                delegate = null
                if (bytes != null) onImageCaptured(bytes)
            }
        }
        delegate = callback
        output.capturePhotoWithSettings(settings, delegate = callback)
    }
}

private class PhotoDelegate(
    private val onResult: (ByteArray?) -> Unit
) : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    override fun captureOutput(output: AVCapturePhotoOutput, didFinishProcessingPhoto: AVCapturePhoto, error: NSError?) {
        if (error != null) Logger.e { "Photo capture failed: ${error.localizedDescription}" }
        onResult(if (error == null) didFinishProcessingPhoto.fileDataRepresentation()?.toByteArray() else null)
    }
}

private fun CameraFacing.position(): AVCaptureDevicePosition = when (this) {
    CameraFacing.FRONT -> AVCaptureDevicePositionFront
    CameraFacing.BACK -> AVCaptureDevicePositionBack
}
