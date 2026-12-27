package org.aals.family.chore

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import co.touchlab.kermit.Logger
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.presentation.ObserveAsEvents
import org.aals.family.chore.feature.auth.presentation.navigation.AuthGraph
import org.aals.family.chore.feature.auth.presentation.navigation.ServerDiscoveryRoute
import org.aals.family.chore.feature.auth.presentation.navigation.UserSelectionRoute
import org.aals.family.chore.feature.auth.presentation.navigation.WelcomeRoute
import org.aals.family.chore.feature.auth.presentation.navigation.authGraph
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardGraph
import org.aals.family.chore.feature.dashboard.presentation.navigation.dashboardGraph
import org.aals.family.chore.feature.dashboard.presentation.navigation.navigateToDashboardFor
import org.aals.family.chore.presentation.LoadingScreen
import org.aals.family.chore.presentation.MainEvent
import org.aals.family.chore.presentation.MainState
import org.aals.family.chore.presentation.MainViewModel
import org.aals.family.chore.presentation.util.LanguageProvider
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
@Preview
fun App(
    viewModel: MainViewModel = koinViewModel(),
    logger: Logger = koinInject { parametersOf("App") }
) {
    val navController = rememberNavController()
    val state by viewModel.state.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is MainEvent.NavigateToUserSelection -> {
                logger.d { "Logging out to UserSelection for family: ${event.familyId}" }
                navController.navigate(UserSelectionRoute(familyId = event.familyId, signInAgain = event.signInAgain)) {
                    popUpTo(DashboardGraph) { inclusive = true }
                }
            }
            is MainEvent.NavigateToWelcome -> {
                logger.d { "Pairing lost, back to Welcome" }
                navController.navigate(WelcomeRoute(pairingLost = event.pairingLost)) {
                    popUpTo(AuthGraph) { inclusive = true }
                }
            }
            MainEvent.NavigateToAuth -> {
                logger.d { "Logging out to AuthGraph (no familyId)" }
                navController.navigate(AuthGraph) {
                    popUpTo(DashboardGraph) { inclusive = true }
                }
            }
        }
    }

    val currentState = state
    val language = (currentState as? MainState.Success)?.language ?: AppLanguage.ENGLISH

    LanguageProvider(language = language) {
        key(language) {
            MaterialTheme {
                when (val currentMainState = state) {
                    MainState.Loading -> LoadingScreen()
                    is MainState.Success -> {
                        val authStartDestination = currentMainState.startDestination
                        NavHost(
                            navController = navController,
                            startDestination = if (authStartDestination is DashboardGraph) DashboardGraph else AuthGraph
                        ) {
                            authGraph(
                                navController = navController,
                                startDestination = if (authStartDestination is DashboardGraph) ServerDiscoveryRoute() else authStartDestination,
                                onOnboardingComplete = { role ->
                                    viewModel.onOnboardingComplete()
                                    scope.launch {
                                        logger.d { "Onboarding complete (role=$role), navigating to Dashboard" }
                                        navController.navigateToDashboardFor(role, popUp = AuthGraph)
                                    }
                                },
                                onPairingLost = viewModel::onPairingLost
                            )

                            dashboardGraph(
                                navController = navController,
                                onLogout = { _, familyId -> viewModel.onLogout(familyId) },
                                onSignInAgain = { familyId -> viewModel.onLogout(familyId, signInAgain = true) }
                            )
                        }
                    }
                }
            }
        }
    }
}
