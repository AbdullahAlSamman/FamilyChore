package org.aals.family.chore.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import org.aals.family.chore.core.domain.model.AppLanguage

/**
 * Provides the layout direction of the chosen language. The platform side effect (`AppleLanguages`) is applied by
 * `IosAppLocaleApplier` from `MainViewModel`, not in composition; `App.kt` recomposes on `key(language)`.
 */
@Composable
actual fun LanguageProvider(language: AppLanguage, content: @Composable () -> Unit) {
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        content()
    }
}
