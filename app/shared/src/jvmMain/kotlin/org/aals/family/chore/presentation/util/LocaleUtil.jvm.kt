package org.aals.family.chore.presentation.util

import androidx.compose.runtime.Composable
import org.aals.family.chore.core.domain.model.AppLanguage

// Default locale is applied by AppLocaleApplier (JvmAppLocaleApplier) from MainViewModel.
@Composable
actual fun LanguageProvider(language: AppLanguage, content: @Composable () -> Unit) {
    content()
}
