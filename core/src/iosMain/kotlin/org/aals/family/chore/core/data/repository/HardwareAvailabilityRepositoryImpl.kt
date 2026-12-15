package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository

class IosHardwareAvailabilityRepository : HardwareAvailabilityRepository {
    // Camera capture is not currently surfaced on iOS in the app; keep behavior
    // consistent with the previous platform implementation.
    override fun hasCamera(): Boolean = true
}
