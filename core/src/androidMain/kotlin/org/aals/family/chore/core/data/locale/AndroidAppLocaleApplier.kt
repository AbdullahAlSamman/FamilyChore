package org.aals.family.chore.core.data.locale

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.model.AppLanguage
import java.util.Locale

/**
 * Applies the app language to the JVM default locale and application resources.
 *
 * The activity declares `configChanges` for locale/orientation, so it is not recreated on rotation and the
 * system resets the default locale and app resources to the device language. A [ComponentCallbacks] on the
 * application context re-applies the last chosen language after every configuration change. Compose layout
 * direction is driven separately by the chosen language (`LocaleUtil.android.kt`).
 */
class AndroidAppLocaleApplier(
    context: Context
) : AppLocaleApplier {
    private val appContext = context.applicationContext ?: context

    @Volatile
    private var current: AppLanguage? = null

    init {
        appContext.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                val language = current ?: return
                if (newConfig.locales[0]?.language != language.isoCode || Locale.getDefault().language != language.isoCode) {
                    applyLocale(language)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }

    override fun apply(language: AppLanguage) {
        current = language
        applyLocale(language)
    }

    private fun applyLocale(language: AppLanguage) {
        val locale = Locale(language.isoCode)
        Locale.setDefault(locale)
        val resources = appContext.resources
        val configuration = Configuration(resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }
}
