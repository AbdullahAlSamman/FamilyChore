package org.aals.family.chore.core.presentation.camera

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.readValue
import platform.AVFoundation.AVAuthorizationStatus
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDevicePosition
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.defaultDeviceWithDeviceType
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

/** What to do with a camera permission request for an `AVAuthorizationStatus`. */
enum class CameraAccess { GRANTED, DENIED, ASK }

/** Denied and restricted answer at once (iOS never shows the dialog again); only not-determined asks. */
fun cameraAccessFor(status: AVAuthorizationStatus): CameraAccess = when (status) {
    AVAuthorizationStatusAuthorized -> CameraAccess.GRANTED
    AVAuthorizationStatusNotDetermined -> CameraAccess.ASK
    else -> CameraAccess.DENIED
}

/** The preferred camera at [position], else any video device; `null` when the device has none (simulator). */
fun cameraDevice(position: AVCaptureDevicePosition): AVCaptureDevice? =
    builtInCamera(position) ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)

/** The camera at [position], or `null` if the device has none there. */
fun builtInCamera(position: AVCaptureDevicePosition): AVCaptureDevice? =
    AVCaptureDevice.defaultDeviceWithDeviceType(AVCaptureDeviceTypeBuiltInWideAngleCamera, AVMediaTypeVideo, position)

/** Runs [block] on the main queue; AVFoundation calls back on its own queues. */
fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)

/**
 * Owns an [AVCaptureSession] for a Compose screen. `startRunning`/`stopRunning` block, so they run on a serial
 * background queue; callers start it in a `DisposableEffect` and stop it in `onDispose`.
 */
class CameraSessionRunner(val session: AVCaptureSession = AVCaptureSession()) {
    private val queue = dispatch_queue_create("org.aals.family.chore.camera", null)

    fun start() = dispatch_async(queue) { if (!session.running) session.startRunning() }

    /** Changes the session on its own queue, so that it never overlaps a start or stop. */
    fun configure(change: AVCaptureSession.() -> Unit) = dispatch_async(queue) {
        session.beginConfiguration()
        session.change()
        session.commitConfiguration()
    }

    /** Runs [block] on the main queue once every change asked for so far is done. */
    fun afterChanges(block: () -> Unit) = dispatch_async(queue) { onMain(block) }

    fun stop() = dispatch_async(queue) { if (session.running) session.stopRunning() }
}

/** UIView hosting the live preview; keeps the preview layer sized to the view (a zero frame shows black). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class CameraPreviewView(session: AVCaptureSession) : UIView(frame = CGRectZero.readValue()) {
    private val previewLayer = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
    }

    @ObjCAction
    override fun layoutSubviews() {
        super.layoutSubviews()
        previewLayer.frame = bounds
    }
}
