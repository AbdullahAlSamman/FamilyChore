package org.aals.family.chore.core.data.local

import okio.Path
import okio.Path.Companion.toPath

/**
 * Resolves and exposes the app-private pictures directory where local profile
 * pictures are copied and stored. The base directory is supplied per-platform
 * (Android filesDir, iOS Documents, JVM user home) via the [baseDir] constructor
 * argument, matching how [DataStoreFactory] receives its path.
 */
class ProfilePictureStorage(
    private val baseDir: String,
) {
    /** Absolute path of the app-private pictures directory. */
    fun picturesDirectory(): Path = "$baseDir/profile_pictures".toPath()
}
