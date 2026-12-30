package org.aals.family.chore.core.presentation.components

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class CameraFacingTest {

    @Test
    fun `the wanted camera is opened if the device has it`() {
        val both = setOf(CameraFacing.FRONT, CameraFacing.BACK)

        assertThat(cameraToOpen(CameraFacing.BACK, both)).isEqualTo(CameraFacing.BACK)
        assertThat(cameraToOpen(CameraFacing.FRONT, both)).isEqualTo(CameraFacing.FRONT)
    }

    @Test
    fun `a device with one camera opens that one`() {
        assertThat(cameraToOpen(CameraFacing.BACK, setOf(CameraFacing.FRONT))).isEqualTo(CameraFacing.FRONT)
        assertThat(cameraToOpen(CameraFacing.FRONT, setOf(CameraFacing.BACK))).isEqualTo(CameraFacing.BACK)
        assertThat(cameraToOpen(CameraFacing.BACK, emptySet())).isNull()
    }

    @Test
    fun `switching goes back and forth`() {
        assertThat(CameraFacing.BACK.other()).isEqualTo(CameraFacing.FRONT)
        assertThat(CameraFacing.FRONT.other()).isEqualTo(CameraFacing.BACK)
    }
}
