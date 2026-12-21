package org.aals.family.chore.core.presentation.camera

import assertk.assertThat
import assertk.assertions.isEqualTo
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import kotlin.test.Test

class CameraAccessTest {

    @Test
    fun `authorized is granted without a dialog`() {
        assertThat(cameraAccessFor(AVAuthorizationStatusAuthorized)).isEqualTo(CameraAccess.GRANTED)
    }

    @Test
    fun `not determined asks the user`() {
        assertThat(cameraAccessFor(AVAuthorizationStatusNotDetermined)).isEqualTo(CameraAccess.ASK)
    }

    @Test
    fun `denied is refused at once because iOS never shows the dialog again`() {
        assertThat(cameraAccessFor(AVAuthorizationStatusDenied)).isEqualTo(CameraAccess.DENIED)
    }

    @Test
    fun `restricted by parental controls or MDM is refused at once`() {
        assertThat(cameraAccessFor(AVAuthorizationStatusRestricted)).isEqualTo(CameraAccess.DENIED)
    }
}
