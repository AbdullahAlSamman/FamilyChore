package org.aals.family.chore.core.data.local

import okio.Path
import okio.Path.Companion.toPath

/**
 * Resolves and exposes the app-private pictures directory where local chore
 * images are copied and stored. The base directory is supplied per-platform
 * (Android filesDir, iOS Documents, JVM user home) via the [baseDir] constructor
 * argument.
 */
class ChoreImageStorage(
    private val baseDir: String,
) {
    /** Absolute path of the app-private pictures directory. */
    fun picturesDirectory(): Path = "$baseDir/chore_images".toPath()

    /** Absolute path of the photo proofs taken in single-device mode. */
    fun proofsDirectory(): Path = "$baseDir/chore_proofs".toPath()
}
