package org.aals.family.chore.feature.auth.presentation.qr_scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.UIKitView
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.qr_error_no_camera
import kotlinx.cinterop.ExperimentalForeignApi
import org.aals.family.chore.core.presentation.camera.CameraPreviewView
import org.aals.family.chore.core.presentation.camera.CameraSessionRunner
import org.aals.family.chore.core.presentation.camera.cameraDevice
import org.jetbrains.compose.resources.stringResource
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.darwin.NSObject
import platform.darwin.dispatch_get_main_queue

/**
 * Back-camera QR scanning with `AVCaptureMetadataOutput` (no ML Kit on iOS). Results arrive on the main queue and,
 * like Android, every detected frame is reported; the ViewModel ignores repeats. Without a camera (simulator) it
 * shows the unsupported text and the user joins by manual URL instead.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun QrScannerView(
    onQrCodeScanned: (String) -> Unit,
    modifier: Modifier
) {
    val currentOnScanned = rememberUpdatedState(onQrCodeScanned)
    val scanner = remember {
        cameraDevice(AVCaptureDevicePositionBack)?.let { QrScanner(it) { code -> currentOnScanned.value(code) } }
    }

    if (scanner == null) {
        Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
            Text(stringResource(Res.string.qr_error_no_camera), color = Color.White)
        }
        return
    }

    DisposableEffect(scanner) {
        scanner.runner.start()
        onDispose { scanner.runner.stop() }
    }
    UIKitView(factory = { CameraPreviewView(scanner.runner.session) }, modifier = modifier)
}

@OptIn(ExperimentalForeignApi::class)
private class QrScanner(device: AVCaptureDevice, onCode: (String) -> Unit) {
    val runner = CameraSessionRunner()

    /** Strong reference: the metadata output holds its delegate weakly. */
    private val delegate = QrDelegate(onCode)

    init {
        val session = runner.session
        session.beginConfiguration()
        val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null)
        if (input != null && session.canAddInput(input)) session.addInput(input) else Logger.e { "Camera input unavailable" }
        val output = AVCaptureMetadataOutput()
        val outputAdded = session.canAddOutput(output)
        if (outputAdded) session.addOutput(output) else Logger.e { "QR metadata output unavailable" }
        session.commitConfiguration()
        if (outputAdded) {
            output.setMetadataObjectsDelegate(delegate, queue = dispatch_get_main_queue())
            // Types are only valid once the output is attached to a configured session with an input.
            if (output.availableMetadataObjectTypes.contains(AVMetadataObjectTypeQRCode)) {
                output.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
            }
        }
    }
}

private class QrDelegate(
    private val onCode: (String) -> Unit
) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputMetadataObjects: List<*>,
        fromConnection: AVCaptureConnection
    ) {
        didOutputMetadataObjects
            .filterIsInstance<AVMetadataMachineReadableCodeObject>()
            .firstOrNull { it.type == AVMetadataObjectTypeQRCode }
            ?.stringValue
            ?.let(onCode)
    }
}
