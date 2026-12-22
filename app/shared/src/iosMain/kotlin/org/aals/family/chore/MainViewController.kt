package org.aals.family.chore

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.window.ComposeUIViewController

/** [onFirstFrame] runs once the first Compose frame has been drawn, so the launch screen behind it can go. */
fun MainViewController(onFirstFrame: () -> Unit) = ComposeUIViewController {
    App()
    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } } // the second frame starts after the first one was drawn
        onFirstFrame()
    }
}
