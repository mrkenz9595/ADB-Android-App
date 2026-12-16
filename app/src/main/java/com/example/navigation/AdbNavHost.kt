package com.example.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.presentation.appdetails.AppDetailsScreen
import com.example.presentation.appmanager.AppManagerScreen
import com.example.presentation.connection.ConnectionScreen
import com.example.presentation.dashboard.DashboardScreen
import com.example.presentation.install.InstallApkScreen
import com.example.presentation.settings.SettingsScreen

private data class TopLevelNavItem(
    val route: Any,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelItems = listOf(
    TopLevelNavItem(
        route = DashboardRoute,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard"
    ),
    TopLevelNavItem(
        route = ConnectionRoute,
        labelRes = R.string.nav_connect,
        selectedIcon = Icons.Rounded.WifiTethering,
        unselectedIcon = Icons.Outlined.WifiTethering,
        testTag = "nav_connect"
    ),
    TopLevelNavItem(
        route = AppManagerRoute,
        labelRes = R.string.nav_apps,
        selectedIcon = Icons.Rounded.Apps,
        unselectedIcon = Icons.Outlined.Apps,
        testTag = "nav_apps"
    ),
    TopLevelNavItem(
        route = InstallApkRoute,
        labelRes = R.string.nav_install,
        selectedIcon = Icons.Rounded.SystemUpdateAlt,
        unselectedIcon = Icons.Outlined.SystemUpdateAlt,
        testTag = "nav_install"
    ),
    TopLevelNavItem(
        route = SettingsRoute,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

@Composable
fun AdbManagerShell(
    navController: NavHostController = rememberNavController()
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isDetailsScreen = currentDestination?.hasRoute<AppDetailsRoute>() == true
    var appsRefreshSignal by rememberSaveable { mutableIntStateOf(0) }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail && !isDetailsScreen) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        topLevelItems.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isDetailsScreen) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        topLevelItems.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = DashboardRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<DashboardRoute> {
                        DashboardScreen(
                            onNavigateToConnect = { navigateTopLevel(ConnectionRoute) },
                            onNavigateToApps = { navigateTopLevel(AppManagerRoute) },
                            onNavigateToInstall = { navigateTopLevel(InstallApkRoute) }
                        )
                    }

                    composable<ConnectionRoute> {
                        ConnectionScreen(
                            onOpenAppManager = { navigateTopLevel(AppManagerRoute) }
                        )
                    }

                    composable<AppManagerRoute> {
                        AppManagerScreen(
                            refreshSignal = appsRefreshSignal,
                            onOpenAppDetails = { pkg ->
                                navController.navigate(AppDetailsRoute(packageName = pkg))
                            },
                            onNavigateToConnect = { navigateTopLevel(ConnectionRoute) }
                        )
                    }

                    composable<AppDetailsRoute> {
                        AppDetailsScreen(
                            onNavigateBack = { navController.popBackStack() },
                            onUninstallSuccess = {
                                appsRefreshSignal++
                                navController.popBackStack()
                            }
                        )
                    }

                    composable<InstallApkRoute> {
                        InstallApkScreen(
                            onNavigateToConnect = { navigateTopLevel(ConnectionRoute) }
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen()
                    }
                }
            }
        }
    }
}
