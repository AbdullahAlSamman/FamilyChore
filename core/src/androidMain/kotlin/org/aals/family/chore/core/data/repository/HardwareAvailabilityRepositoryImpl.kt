package org.aals.family.chore.core.data.repository

import android.content.Context
import android.content.pm.PackageManager
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository

class AndroidHardwareAvailabilityRepository(
    context: Context,
) : HardwareAvailabilityRepository {

    private val packageManager = context.packageManager

    override fun hasCamera(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}
