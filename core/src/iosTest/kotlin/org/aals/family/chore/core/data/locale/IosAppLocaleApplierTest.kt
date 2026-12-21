package org.aals.family.chore.core.data.locale

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.startsWith
import org.aals.family.chore.core.data.locale.IosAppLocaleApplier.Companion.APPLE_LANGUAGES_KEY
import org.aals.family.chore.core.domain.model.AppLanguage
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

class IosAppLocaleApplierTest {

    private val defaults = NSUserDefaults.standardUserDefaults
    private var saved: Any? = null

    @BeforeTest
    fun setUp() {
        saved = defaults.objectForKey(APPLE_LANGUAGES_KEY)
    }

    @AfterTest
    fun tearDown() {
        if (saved == null) defaults.removeObjectForKey(APPLE_LANGUAGES_KEY) else defaults.setObject(saved, APPLE_LANGUAGES_KEY)
    }

    @Test
    fun `apply arabic makes it the first preferred language`() {
        IosAppLocaleApplier().apply(AppLanguage.ARABIC)

        assertThat(defaults.stringArrayForKey(APPLE_LANGUAGES_KEY)?.first()).isEqualTo("ar")
        assertThat(NSLocale.preferredLanguages.first() as String).startsWith("ar")
    }

    @Test
    fun `apply english after arabic switches back`() {
        val applier = IosAppLocaleApplier()
        applier.apply(AppLanguage.ARABIC)
        applier.apply(AppLanguage.ENGLISH)

        assertThat(defaults.stringArrayForKey(APPLE_LANGUAGES_KEY)?.first()).isEqualTo("en")
        assertThat(NSLocale.preferredLanguages.first() as String).startsWith("en")
    }
}
