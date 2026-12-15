package org.aals.family.chore.core.data.locale

import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.model.AppLanguage
import java.util.Locale

class JvmAppLocaleApplier : AppLocaleApplier {
    override fun apply(language: AppLanguage) {
        Locale.setDefault(Locale(language.isoCode))
    }
}
