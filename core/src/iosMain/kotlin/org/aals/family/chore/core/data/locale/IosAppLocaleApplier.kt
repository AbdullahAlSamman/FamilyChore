package org.aals.family.chore.core.data.locale

import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.model.AppLanguage
import platform.Foundation.NSUserDefaults

/**
 * Makes the chosen language the first entry of the app's `AppleLanguages` user default. `NSLocale.preferredLanguages`
 * (read by Compose resources) follows it at once, and iOS uses it for bundle strings (permission texts) on the next launch.
 * Layout direction is provided by `LanguageProvider` (`LocaleUtil.ios.kt`); `App.kt` recomposes on `key(language)`.
 */
class IosAppLocaleApplier : AppLocaleApplier {
    override fun apply(language: AppLanguage) {
        NSUserDefaults.standardUserDefaults.setObject(listOf(language.isoCode), forKey = APPLE_LANGUAGES_KEY)
    }

    companion object {
        const val APPLE_LANGUAGES_KEY = "AppleLanguages"
    }
}
