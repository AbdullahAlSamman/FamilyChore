package org.aals.family.chore.feature.dashboard.presentation.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import kotlinx.serialization.Serializable
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.feature.dashboard.presentation.ChildDashboardRoot
import org.aals.family.chore.feature.dashboard.presentation.ParentDashboardRoot
import org.aals.family.chore.feature.dashboard.presentation.settings.SettingsRoot

@Serializable object DashboardGraph

/** Role routes: the route selects which ViewModel runs; each ViewModel still verifies the real role and fails closed. */
@Serializable object ParentDashboardRoute
@Serializable object ChildDashboardRoute
@Serializable object SettingsRoute

sealed interface DashboardTabRoute

/** Tabs of the parent dashboard: Overview, Tasks, Behavior, Rewards, Family. */
sealed interface ParentTabRoute : DashboardTabRoute

/** Tabs of the child dashboard: Today, History, Store. */
sealed interface ChildTabRoute : DashboardTabRoute

// Parent Routes
@Serializable object ParentOverviewRoute : ParentTabRoute
@Serializable object ParentTasksRoute : ParentTabRoute
@Serializable object BehaviorRoute : ParentTabRoute
@Serializable object ParentRewardsRoute : ParentTabRoute
@Serializable object FamilyManagementRoute : ParentTabRoute

// Child Routes
@Serializable object ChildTodayRoute : ChildTabRoute
@Serializable object HistoryRoute : ChildTabRoute
@Serializable object ChildRewardsRoute : ChildTabRoute

fun NavGraphBuilder.dashboardGraph(
    navController: NavController,
    onLogout: (isServerOnline: Boolean, familyId: String?) -> Unit,
    onSignInAgain: (familyId: String?) -> Unit,
) {
    navigation<DashboardGraph>(
        startDestination = ChildDashboardRoute
    ) {
        composable<ParentDashboardRoute> {
            ParentDashboardRoot(
                onLogout = onLogout,
                onSignInAgain = onSignInAgain,
                onNavigateToSettings = { navController.navigate(SettingsRoute) },
                onRoleMismatch = { role -> navController.navigateToDashboardFor(role, popUp = ParentDashboardRoute) }
            )
        }
        composable<ChildDashboardRoute> {
            ChildDashboardRoot(
                onLogout = onLogout,
                onSignInAgain = onSignInAgain,
                onNavigateToSettings = { navController.navigate(SettingsRoute) },
                onRoleMismatch = { role -> navController.navigateToDashboardFor(role, popUp = ChildDashboardRoute) }
            )
        }
        composable<SettingsRoute> {
            SettingsRoot(
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}

/** Navigates to the dashboard matching [role]; a null role falls back to the least-privileged child dashboard. */
fun NavController.navigateToDashboardFor(role: UserRole?, popUp: Any? = null) {
    val destination: Any = if (role == UserRole.PARENT) ParentDashboardRoute else ChildDashboardRoute
    navigate(destination) {
        if (popUp != null) popUpTo(popUp) { inclusive = true }
    }
}
