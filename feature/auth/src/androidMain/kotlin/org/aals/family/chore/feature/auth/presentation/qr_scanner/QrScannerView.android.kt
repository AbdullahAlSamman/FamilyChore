package org.aals.family.chore.feature.auth.presentation.qr_scanner

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import co.touchlab.kermit.Logger
import android.os.Handler
import android.os.Looper
import android.util.Size
import java.util.concurrent.Executor
import java.util.concurrent.Executors

// CameraX analyses 640x480 by default, which is coarse for an invite code (token, server, family, user).
private val ANALYSIS_SIZE = Size(1280, 720)

@Composable
actual fun QrScannerView(
    onQrCodeScanned: (String) -> Unit,
    modifier: Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember { Executor { command -> Handler(Looper.getMainLooper()).post(command) } }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val decoder = remember { QrDecoder() }

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                // The default surface ignores clipping and is drawn over the text below the preview.
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            // Context comes from the AndroidView factory, not LocalContext.
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(ANALYSIS_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            )
                            .build()
                    )
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(analysisExecutor) { frame ->
                            val qrCode = frame.use {
                                val luminance = it.planes[0]
                                decoder.decode(luminance.buffer, luminance.rowStride, it.width, it.height)
                            }
                            if (qrCode != null) mainExecutor.execute { onQrCodeScanned(qrCode) }
                        }
                    }

                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                } catch (exc: Exception) {
                    Logger.e(exc) { "Error binding camera to lifecycle" }
                }
            }, mainExecutor)
            previewView
        },
        modifier = modifier.clipToBounds()
    )
}
