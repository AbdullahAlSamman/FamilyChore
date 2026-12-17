package org.aals.family.chore.core.domain.config

/**
 * Build facts the shared code may need, bound per platform in `platformModule`.
 * [isDebug] gates diagnostics that must never ship in release builds (e.g. HTTP body logging).
 */
data class AppBuildInfo(val isDebug: Boolean)
