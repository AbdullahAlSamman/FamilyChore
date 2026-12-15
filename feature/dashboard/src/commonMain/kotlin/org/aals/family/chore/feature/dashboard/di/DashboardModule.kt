package org.aals.family.chore.feature.dashboard.di

import org.aals.family.chore.feature.dashboard.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.ChildDashboardViewModel
import org.aals.family.chore.feature.dashboard.presentation.ParentDashboardViewModel
import org.aals.family.chore.feature.dashboard.presentation.settings.SettingsViewModel
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val dashboardModule = module {
    factoryOf(::FilterChoresForUserUseCase)
    factoryOf(::PendingCountsUseCase)
    viewModelOf(::ParentDashboardViewModel)
    viewModelOf(::ChildDashboardViewModel)
    viewModelOf(::SettingsViewModel)
}
