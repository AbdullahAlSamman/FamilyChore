package org.aals.family.chore.core.presentation.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import co.touchlab.kermit.Logger
import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.util.concurrent.Executor

@Composable
actual fun CameraCaptureView(
    initialFacing: CameraFacing,
    onImageCaptured: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember { Executor { command -> Handler(Looper.getMainLooper()).post(command) } }
    val imageCapture = remember { ImageCapture.Builder().build() }
    val preview = remember { Preview.Builder().build() }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var wantedFacing by rememberSaveable { mutableStateOf(initialFacing) }
    val available = remember(cameraProvider) {
        CameraFacing.entries.filter { cameraProvider?.hasCamera(it.selector()) == true }.toSet()
    }
    val facing = cameraToOpen(wantedFacing, available)

    DisposableEffect(cameraProvider, facing, lifecycleOwner) {
        val provider = cameraProvider
        if (provider != null && facing != null) {
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, facing.selector(), preview, imageCapture)
            } catch (exc: Exception) {
                Logger.e(exc) { "Error binding camera to lifecycle" }
            }
        }
        onDispose { provider?.unbind(preview, imageCapture) }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                // Context comes from the AndroidView factory, not LocalContext.
                preview.surfaceProvider = previewView.surfaceProvider
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({ cameraProvider = cameraProviderFuture.get() }, mainExecutor)
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        IconButton(
            onClick = onCancel,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
        ) {
            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
        }

        if (facing != null && available.size > 1) {
            SwitchCameraButton(
                onClick = { wantedFacing = facing.other() },
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
            )
        }

        IconButton(
            onClick = {
                imageCapture.takePicture(mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val buffer: ByteBuffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        image.close()
                        onImageCaptured(bytes)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Logger.e(exception) { "Image capture failed" }
                    }
                })
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(32.dp)
                .size(64.dp)
                .background(Color.White.copy(alpha = 0.5f), CircleShape)
        ) {
            Icon(Icons.Default.CameraAlt, contentDescription = "Take Photo", tint = Color.Black)
        }
    }
}

private fun CameraFacing.selector(): CameraSelector = when (this) {
    CameraFacing.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
    CameraFacing.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
}
