package org.aals.family.chore.core.data.locale

import android.content.Context
import android.content.res.Configuration
import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.model.AppLanguage
import java.util.Locale

class AndroidAppLocaleApplier(
    private val context: Context
) : AppLocaleApplier {
    override fun apply(language: AppLanguage) {
        val locale = Locale(language.isoCode)
        Locale.setDefault(locale)
        val resources = context.resources
        val configuration = Configuration(resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }
}
