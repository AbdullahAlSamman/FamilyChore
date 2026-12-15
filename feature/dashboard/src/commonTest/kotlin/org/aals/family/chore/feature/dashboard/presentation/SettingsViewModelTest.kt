package org.aals.family.chore.feature.dashboard.presentation

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.feature.dashboard.presentation.settings.SettingsAction
import org.aals.family.chore.feature.dashboard.presentation.settings.SettingsState
import org.aals.family.chore.feature.dashboard.presentation.settings.SettingsViewModel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var viewModel: SettingsViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        tokenStorage = FakeTokenStorage()
        viewModel = SettingsViewModel(AppPreferencesRepositoryImpl(tokenStorage))
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `state emits Content with default language when none stored`() = runTest {
        viewModel.state.test {
            var item = awaitItem()
            if (item is SettingsState.Loading) item = awaitItem()
            assertThat(item).isEqualTo(SettingsState.Content(AppLanguage.ENGLISH))
        }
    }

    @Test
    fun `changing language persists and updates state`() = runTest {
        viewModel.state.test {
            var item = awaitItem()
            if (item is SettingsState.Loading) item = awaitItem()
            viewModel.onAction(SettingsAction.ChangeLanguage(AppLanguage.ARABIC))
            assertThat(awaitItem()).isEqualTo(SettingsState.Content(AppLanguage.ARABIC))
        }
        assertThat(tokenStorage.getLanguage()).isEqualTo(AppLanguage.ARABIC.isoCode)
    }
}
