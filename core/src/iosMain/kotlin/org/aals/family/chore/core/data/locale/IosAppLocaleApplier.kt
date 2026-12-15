package org.aals.family.chore.core.data.locale

import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.model.AppLanguage

// TODO: apply the selected language to NSLocale/AppleLanguages. No-op until the iOS app is verified on a Mac;
// documented in core/README.md. Compose layout direction is still handled by LanguageProvider.
class IosAppLocaleApplier : AppLocaleApplier {
    override fun apply(language: AppLanguage) = Unit
}
