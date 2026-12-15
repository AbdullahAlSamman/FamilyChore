package org.aals.family.chore.presentation.util

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import org.aals.family.chore.core.domain.model.AppLanguage
import java.util.Locale

/**
 * Provides layout direction and a locale-adjusted [Configuration] to Compose. Platform side effects
 * (default locale, resources) are applied by `AppLocaleApplier` from `MainViewModel`, not in composition.
 */
@Composable
actual fun LanguageProvider(language: AppLanguage, content: @Composable () -> Unit) {
    val baseConfiguration = LocalConfiguration.current
    val configuration = remember(baseConfiguration, language) {
        val locale = Locale(language.isoCode)
        Configuration(baseConfiguration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
    }
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalConfiguration provides configuration
    ) {
        key(language) {
            content()
        }
    }
}
