package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo

/** `false` on the simulator and on devices without a camera, so the UI offers gallery/presets instead. */
class IosHardwareAvailabilityRepository : HardwareAvailabilityRepository {
    override fun hasCamera(): Boolean = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) != null
}
