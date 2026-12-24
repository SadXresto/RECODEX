package com.recodex.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.ui.screens.AnalyzerScreen
import com.recodex.studio.ui.screens.DashboardScreen
import com.recodex.studio.ui.screens.EditorScreen
import com.recodex.studio.ui.screens.ProjectsScreen
import com.recodex.studio.ui.screens.ProtoStudioScreen
import com.recodex.studio.ui.screens.SettingsScreen
import com.recodex.studio.ui.screens.TranslatorScreen
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.ElectricBlueSoft
import com.recodex.studio.ui.theme.Graphite
import com.recodex.studio.ui.theme.Navy
import com.recodex.studio.ui.theme.TextSecondary

object Routes {
    const val DASHBOARD = "dashboard"
    const val ANALYZER = "analyzer"
    const val TRANSLATOR = "translator"
    const val PROTO = "proto"
    const val EDITOR = "editor"
    const val PROJECTS = "projects"
    const val SETTINGS = "settings"
}

private data class NavItem(val route: String, val label: String, val icon: ImageVector)

private val navItems = listOf(
    NavItem(Routes.DASHBOARD, "Home", Icons.Default.Home),
    NavItem(Routes.ANALYZER, "APK", Icons.Default.Search),
    NavItem(Routes.TRANSLATOR, "Translate", Icons.Default.Translate),
    NavItem(Routes.PROTO, "Proto", Icons.Default.Code),
    NavItem(Routes.EDITOR, "Editor", Icons.Default.Edit),
    NavItem(Routes.PROJECTS, "Projects", Icons.Default.Folder),
    NavItem(Routes.SETTINGS, "Settings", Icons.Default.Settings),
)

private fun navigateTo(nav: NavHostController, route: String) {
    if (nav.currentDestination?.route == route) return
    nav.navigate(route) {
        launchSingleTop = true
        restoreState = true
    }
}

private fun openProject(vm: WorkspaceViewModel, nav: NavHostController, project: ProjectEntity) {
    vm.focusProject(project.id)
    when (project.kind) {
        ProjectEntity.KIND_APK -> navigateTo(nav, Routes.ANALYZER)
        ProjectEntity.KIND_PROTO -> navigateTo(nav, Routes.PROTO)
        else -> navigateTo(nav, Routes.PROJECTS)
    }
}

@Composable
fun RecodexApp(vm: WorkspaceViewModel) {
    val nav = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.DASHBOARD

    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Graphite)) {
        val wide = maxWidth >= 840.dp
        Scaffold(
            containerColor = Graphite,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!wide) {
                    NavigationBar(containerColor = Navy, tonalElevation = 0.dp) {
                        navItems.forEach { item ->
                            NavigationBarItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateTo(nav, item.route) },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, fontSize = 9.5.sp, maxLines = 1, softWrap = false) },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Cyan,
                                    selectedTextColor = Cyan,
                                    indicatorColor = ElectricBlueSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) {
                    NavigationRail(containerColor = Navy, modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(12.dp))
                        navItems.forEach { item ->
                            NavigationRailItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateTo(nav, item.route) },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, fontSize = 10.sp, maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = Cyan,
                                    selectedTextColor = Cyan,
                                    indicatorColor = ElectricBlueSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                ),
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
                NavHost(
                    navController = nav,
                    startDestination = Routes.DASHBOARD,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    composable(Routes.DASHBOARD) {
                        DashboardScreen(vm, onNavigate = { navigateTo(nav, it) }, onOpenProject = { openProject(vm, nav, it) })
                    }
                    composable(Routes.ANALYZER) { AnalyzerScreen(vm, onNavigate = { navigateTo(nav, it) }) }
                    composable(Routes.TRANSLATOR) { TranslatorScreen(vm, onNavigate = { navigateTo(nav, it) }) }
                    composable(Routes.PROTO) { ProtoStudioScreen(vm, onNavigate = { navigateTo(nav, it) }) }
                    composable(Routes.EDITOR) { EditorScreen(vm) }
                    composable(Routes.PROJECTS) { ProjectsScreen(vm, onOpenProject = { openProject(vm, nav, it) }) }
                    composable(Routes.SETTINGS) { SettingsScreen(vm) }
                }
            }
        }
    }
}
