package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AgentScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.theme.CharcoalBase
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object AgentRoute
@Serializable object TasksRoute
@Serializable object HistoryRoute
@Serializable object SettingsRoute

private data class NavTab(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_TABS = listOf(
    NavTab("Home", HomeRoute, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    NavTab("Agent", AgentRoute, Icons.Rounded.Terminal, Icons.Outlined.Terminal, "nav_agent"),
    NavTab("Tasks", TasksRoute, Icons.Rounded.Checklist, Icons.Outlined.Checklist, "nav_tasks"),
    NavTab("History", HistoryRoute, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
    NavTab("Settings", SettingsRoute, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun NemoApp(
    viewModel: NemoViewModel,
    initialTaskId: Long? = null
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val openTasks by viewModel.openTasks.collectAsStateWithLifecycle()
    val historyTasks by viewModel.historyTasks.collectAsStateWithLifecycle()
    val selectedTask by viewModel.selectedTask.collectAsStateWithLifecycle()
    val selectedSteps by viewModel.selectedSteps.collectAsStateWithLifecycle()
    val selectedEvents by viewModel.selectedEvents.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val connectionTestState by viewModel.connectionTestState.collectAsStateWithLifecycle()
    val homeFeedback by viewModel.homeFeedback.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(initialTaskId) {
        if (initialTaskId != null && initialTaskId > 0L) {
            viewModel.selectTask(initialTaskId)
            navController.navigate(AgentRoute) {
                launchSingleTop = true
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val navigateTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = DeepObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = CharcoalBase) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                modifier = Modifier.testTag(tab.testTag),
                                icon = {
                                    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
                                    if (tab.route is TasksRoute && openTasks.isNotEmpty()) {
                                        BadgedBox(badge = { Badge { Text("${openTasks.size}") } }) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonCyan,
                                    selectedTextColor = NeonCyan,
                                    indicatorColor = CyanContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                )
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
                if (useRail) {
                    NavigationRail(containerColor = CharcoalBase) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                modifier = Modifier.testTag(tab.testTag),
                                icon = {
                                    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
                                    Icon(icon, contentDescription = tab.label)
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = NeonCyan,
                                    selectedTextColor = NeonCyan,
                                    indicatorColor = CyanContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                )
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            settings = settings,
                            openTasks = openTasks,
                            feedbackMessage = homeFeedback,
                            onLaunchTask = { goal, maxReq, maxTok, maxDur ->
                                viewModel.launchTask(goal, maxReq, maxTok, maxDur) {
                                    navigateTab(AgentRoute)
                                }
                            },
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            onOpenAgent = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onOpenTasks = { navigateTab(TasksRoute) }
                        )
                    }
                    composable<AgentRoute> {
                        AgentScreen(
                            allTasks = allTasks,
                            selectedTask = selectedTask,
                            steps = selectedSteps,
                            events = selectedEvents,
                            streamingState = streamingState,
                            onSelectTask = { viewModel.selectTask(it) },
                            onPauseTask = { viewModel.pauseTask(it) },
                            onResumeTask = { viewModel.resumeTask(it) },
                            onStopTask = { viewModel.stopTask(it) },
                            onConfirm = { id, approved -> viewModel.submitConfirmation(id, approved) }
                        )
                    }
                    composable<TasksRoute> {
                        TasksScreen(
                            openTasks = openTasks,
                            onInspectTask = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onPauseTask = { viewModel.pauseTask(it) },
                            onResumeTask = { viewModel.resumeTask(it) },
                            onStopTask = { viewModel.stopTask(it) },
                            onDeleteTask = { viewModel.deleteTask(it) },
                            onConfirm = { id, approved -> viewModel.submitConfirmation(id, approved) }
                        )
                    }
                    composable<HistoryRoute> {
                        HistoryScreen(
                            historyTasks = historyTasks,
                            onInspectTask = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onRerunGoal = { goal ->
                                viewModel.launchTask(goal) {
                                    navigateTab(AgentRoute)
                                }
                            },
                            onDeleteTask = { viewModel.deleteTask(it) }
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            settings = settings,
                            connectionTestState = connectionTestState,
                            onUpdateApiKey = { viewModel.updateApiKey(it) },
                            onUpdateBaseUrl = { viewModel.updateBaseUrl(it) },
                            onResetBaseUrl = { viewModel.resetBaseUrl() },
                            onSelectModel = { viewModel.selectModel(it) },
                            onTestConnection = { viewModel.testConnection() },
                            onUpdateBudgets = { req, tok, dur -> viewModel.updateBudgets(req, tok, dur) }
                        )
                    }
                }
            }
        }
    }
}
