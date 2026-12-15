package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository

class JvmHardwareAvailabilityRepository : HardwareAvailabilityRepository {
    override fun hasCamera(): Boolean = false
}
