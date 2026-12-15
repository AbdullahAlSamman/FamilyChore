package org.aals.family.chore.core.domain.locale

import org.aals.family.chore.core.domain.model.AppLanguage

/** Applies the selected [AppLanguage] to the platform (default locale, resources). Per-platform impls live in `platformModule`. */
interface AppLocaleApplier {
    fun apply(language: AppLanguage)
}
