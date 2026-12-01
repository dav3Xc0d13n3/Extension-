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
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.ui.components.ConfirmationModalBottomSheet
import com.example.ui.screens.AboutDiagnosticsScreen
import com.example.ui.screens.AccessibilitySetupScreen
import com.example.ui.screens.AgentScreen
import com.example.ui.screens.BatterySettingsScreen
import com.example.ui.screens.CompanionScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SessionsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.UsageScreen
import com.example.ui.theme.CharcoalBase
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.TextMuted
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object OnboardingRoute
@Serializable object AgentRoute
@Serializable object TasksRoute
@Serializable object SessionsRoute
@Serializable object HistoryRoute
@Serializable object SettingsRoute
@Serializable object AccessibilitySetupRoute
@Serializable object BatterySettingsRoute
@Serializable object UsageRoute
@Serializable object AboutDiagnosticsRoute
@Serializable object CompanionRoute

private data class NavTab(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val COMPACT_NAV_TABS = listOf(
    NavTab("Home", HomeRoute, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    NavTab("Agent", AgentRoute, Icons.Rounded.Terminal, Icons.Outlined.Terminal, "nav_agent"),
    NavTab("Tasks", TasksRoute, Icons.Rounded.Checklist, Icons.Outlined.Checklist, "nav_tasks"),
    NavTab("Sessions", SessionsRoute, Icons.Rounded.Language, Icons.Outlined.Language, "nav_sessions"),
    NavTab("Settings", SettingsRoute, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
)

private val RAIL_NAV_TABS = COMPACT_NAV_TABS + listOf(
    NavTab("Companion", CompanionRoute, Icons.Rounded.Extension, Icons.Outlined.Extension, "nav_companion"),
    NavTab("Usage", UsageRoute, Icons.Rounded.Analytics, Icons.Outlined.Analytics, "nav_usage"),
    NavTab("Diag", AboutDiagnosticsRoute, Icons.Rounded.BugReport, Icons.Outlined.BugReport, "nav_diagnostics")
)

@Composable
fun NemoApp(
    viewModel: NemoViewModel,
    initialTaskId: Long? = null,
    initialOpenSessions: Boolean = false
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val openTasks by viewModel.openTasks.collectAsStateWithLifecycle()
    val historyTasks by viewModel.historyTasks.collectAsStateWithLifecycle()
    val pendingConfirmationTask by viewModel.pendingConfirmationTask.collectAsStateWithLifecycle()
    val selectedTask by viewModel.selectedTask.collectAsStateWithLifecycle()
    val selectedSteps by viewModel.selectedSteps.collectAsStateWithLifecycle()
    val selectedEvents by viewModel.selectedEvents.collectAsStateWithLifecycle()
    val selectedRecoveryEvents by viewModel.selectedRecoveryEvents.collectAsStateWithLifecycle()
    val recentRecoveryEvents by viewModel.recentRecoveryEvents.collectAsStateWithLifecycle()
    val dailyUsageSummaries by viewModel.dailyUsageSummaries.collectAsStateWithLifecycle()
    val taskUsageSummaries by viewModel.taskUsageSummaries.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val connectionTestState by viewModel.connectionTestState.collectAsStateWithLifecycle()
    val apiHealthState by viewModel.apiHealthState.collectAsStateWithLifecycle()
    val homeFeedback by viewModel.homeFeedback.collectAsStateWithLifecycle()
    val securityFeedback by viewModel.securityFeedback.collectAsStateWithLifecycle()
    val allSessions by viewModel.allSessions.collectAsStateWithLifecycle()
    val activeSessions by viewModel.activeSessions.collectAsStateWithLifecycle()
    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isNetworkAvailable by viewModel.isNetworkAvailable.collectAsStateWithLifecycle()
    val browserLiveState by viewModel.browserLiveState.collectAsStateWithLifecycle()
    val hasAnyActiveWork by viewModel.hasAnyActiveWork.collectAsStateWithLifecycle()
    val voiceInputState by viewModel.voiceInputState.collectAsStateWithLifecycle()
    val isTtsSpeaking by viewModel.isTtsSpeaking.collectAsStateWithLifecycle()
    val companionStatus by viewModel.companionStatus.collectAsStateWithLifecycle()
    val activePairingChallenge by viewModel.activePairingChallenge.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val latestCompanionPageContext by viewModel.latestCompanionPageContext.collectAsStateWithLifecycle()
    val pendingCrashRecoveryNotice by viewModel.pendingCrashRecoveryNotice.collectAsStateWithLifecycle()
    var lastCrashReport by remember { mutableStateOf(viewModel.readLastCrashReport(context)) }
    var checkedInitialOnboarding by remember { mutableStateOf(false) }

    var dismissedSheetTaskId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(pendingConfirmationTask?.id) {
        if (pendingConfirmationTask == null) {
            dismissedSheetTaskId = null
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    var pendingVoiceCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val callback = pendingVoiceCallback
        pendingVoiceCallback = null
        if (granted && callback != null) {
            viewModel.startVoiceInput(callback)
        } else if (!granted) {
            viewModel.onMicPermissionDenied()
        }
    }

    val requestVoiceInput: ((String) -> Unit) -> Unit = { onTranscript ->
        viewModel.stopSpeaking()
        if (viewModel.hasRecordAudioPermission()) {
            viewModel.startVoiceInput(onTranscript)
        } else {
            pendingVoiceCallback = onTranscript
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshAccessibilityStatus()
        viewModel.checkCrashRecoveryFlag(context)
        lastCrashReport = viewModel.readLastCrashReport(context)
        if (!checkedInitialOnboarding) {
            checkedInitialOnboarding = true
            if (!settings.onboardingCompleted && initialTaskId == null && !initialOpenSessions) {
                navController.navigate(OnboardingRoute) {
                    launchSingleTop = true
                }
            }
        }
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

    LaunchedEffect(initialOpenSessions) {
        if (initialOpenSessions) {
            navController.navigate(SessionsRoute) {
                launchSingleTop = true
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isOnboardingActive = currentDestination?.hasRoute(OnboardingRoute::class) == true

    val navigateTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val confirmationTask = pendingConfirmationTask
    if (confirmationTask != null && !confirmationTask.planApprovalPending && dismissedSheetTaskId != confirmationTask.id) {
        ConfirmationModalBottomSheet(
            task = confirmationTask,
            onApprove = { viewModel.submitConfirmation(confirmationTask.id, true) },
            onDeny = { viewModel.submitConfirmation(confirmationTask.id, false) },
            onDismiss = { dismissedSheetTaskId = confirmationTask.id }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = DeepObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail && !isOnboardingActive) {
                    NavigationBar(containerColor = CharcoalBase) {
                        COMPACT_NAV_TABS.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                modifier = Modifier.testTag(tab.testTag),
                                icon = {
                                    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
                                    when {
                                        tab.route is TasksRoute && openTasks.isNotEmpty() -> {
                                            BadgedBox(badge = { Badge { Text("${openTasks.size}") } }) {
                                                Icon(icon, contentDescription = tab.label)
                                            }
                                        }
                                        tab.route is SessionsRoute && activeSessions.isNotEmpty() -> {
                                            BadgedBox(badge = { Badge { Text("${activeSessions.size}") } }) {
                                                Icon(icon, contentDescription = tab.label)
                                            }
                                        }
                                        else -> Icon(icon, contentDescription = tab.label)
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
                if (useRail && !isOnboardingActive) {
                    NavigationRail(containerColor = CharcoalBase) {
                        RAIL_NAV_TABS.forEach { tab ->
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
                    composable<OnboardingRoute> {
                        OnboardingScreen(
                            settings = settings,
                            connectionTestState = connectionTestState,
                            isAccessibilityEnabled = isAccessibilityEnabled,
                            onUpdateApiKey = { viewModel.updateApiKey(it) },
                            onTestConnection = { viewModel.testConnection() },
                            onSelectModel = { viewModel.selectModel(it) },
                            onRefreshAccessibilityStatus = { viewModel.refreshAccessibilityStatus() },
                            onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings() },
                            onUpdateAccessibilityAllowlist = { viewModel.updateAccessibilityAllowlist(it) },
                            onUpdateAgentSafetySettings = { maxIter, linkPref, askPlans, fallback ->
                                viewModel.updateAgentSafetySettings(maxIter, linkPref, askPlans, fallback)
                            },
                            onUpdateVoicePreferences = { enabled, prog, finalOnly, rate, bg ->
                                viewModel.updateVoicePreferences(enabled, prog, finalOnly, rate, bg)
                            },
                            onUpdateOnboardingState = { completed, step ->
                                viewModel.updateOnboardingState(completed, step)
                            },
                            onCompleteOrSkip = {
                                navController.navigate(HomeRoute) {
                                    popUpTo(HomeRoute) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    composable<HomeRoute> {
                        HomeScreen(
                            settings = settings,
                            openTasks = openTasks,
                            activeSessions = activeSessions,
                            isAccessibilityEnabled = isAccessibilityEnabled,
                            isNetworkAvailable = isNetworkAvailable,
                            apiHealthState = apiHealthState,
                            hasAnyActiveWork = hasAnyActiveWork,
                            feedbackMessage = homeFeedback,
                            voiceInputState = voiceInputState,
                            isTtsSpeaking = isTtsSpeaking,
                            onLaunchTask = { goal, maxReq, maxTok, maxDur ->
                                viewModel.launchTask(goal, maxReq, maxTok, maxDur) {
                                    navigateTab(AgentRoute)
                                }
                            },
                            onStartVoiceInput = requestVoiceInput,
                            onStopVoiceInput = { viewModel.stopVoiceInput() },
                            onStopSpeaking = { viewModel.stopSpeaking() },
                            onClearVoiceError = { viewModel.clearVoiceError() },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            onOpenAgent = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onOpenTasks = { navigateTab(TasksRoute) },
                            onOpenSessions = { navigateTab(SessionsRoute) },
                            onOpenAccessibilitySetup = { navController.navigate(AccessibilitySetupRoute) },
                            onOpenBatterySettings = { navController.navigate(BatterySettingsRoute) },
                            onOpenHistory = { navController.navigate(HistoryRoute) },
                            onOpenUsage = { navController.navigate(UsageRoute) },
                            onOpenDiagnostics = { navController.navigate(AboutDiagnosticsRoute) },
                            onEmergencyStopAll = { viewModel.emergencyStopAll() },
                            pendingCrashRecoveryNotice = pendingCrashRecoveryNotice,
                            onViewCrashReport = {
                                viewModel.dismissCrashRecoveryNotice()
                                lastCrashReport = viewModel.readLastCrashReport(context)
                                navController.navigate(AboutDiagnosticsRoute)
                            },
                            onDismissCrashRecoveryNotice = { viewModel.dismissCrashRecoveryNotice() },
                            onPauseAllTasks = { viewModel.pauseAllTasks() }
                        )
                    }
                    composable<AgentRoute> {
                        AgentScreen(
                            allTasks = allTasks,
                            selectedTask = selectedTask,
                            steps = selectedSteps,
                            events = selectedEvents,
                            recoveryEvents = selectedRecoveryEvents,
                            streamingState = streamingState,
                            apiHealthState = apiHealthState,
                            isNetworkAvailable = isNetworkAvailable,
                            voiceEnabled = settings.voiceEnabled,
                            voiceInputState = voiceInputState,
                            isTtsSpeaking = isTtsSpeaking,
                            onSelectTask = { viewModel.selectTask(it) },
                            onPauseTask = { viewModel.pauseTask(it) },
                            onResumeTask = { viewModel.resumeTask(it) },
                            onRaiseBudgetAndResume = { id, req, tok, dur, ret ->
                                viewModel.raiseBudgetAndResume(id, req, tok, dur, ret)
                            },
                            onStopTask = { viewModel.stopTask(it) },
                            onConfirm = { id, approved -> viewModel.submitConfirmation(id, approved) },
                            onLaunchVoiceGoal = { goal ->
                                viewModel.launchTask(goal) { id ->
                                    viewModel.selectTask(id)
                                }
                            },
                            onStartVoiceInput = requestVoiceInput,
                            onStopVoiceInput = { viewModel.stopVoiceInput() },
                            onStopSpeaking = { viewModel.stopSpeaking() },
                            onClearVoiceError = { viewModel.clearVoiceError() },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            onApprovePlan = { id, edited -> viewModel.approvePlan(id, edited) },
                            onCancelPlan = { id -> viewModel.cancelPlan(id) },
                            onExportTrace = { task, steps, events -> viewModel.exportTaskTrace(task, steps, events) }
                        )
                    }
                    composable<TasksRoute> {
                        TasksScreen(
                            openTasks = openTasks,
                            apiHealthState = apiHealthState,
                            isNetworkAvailable = isNetworkAvailable,
                            onInspectTask = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onPauseTask = { viewModel.pauseTask(it) },
                            onResumeTask = { viewModel.resumeTask(it) },
                            onRaiseBudgetAndResume = { id, req, tok, dur, ret ->
                                viewModel.raiseBudgetAndResume(id, req, tok, dur, ret)
                            },
                            onStopTask = { viewModel.stopTask(it) },
                            onDeleteTask = { viewModel.deleteTask(it) },
                            onConfirm = { id, approved -> viewModel.submitConfirmation(id, approved) },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            onOpenHistory = { navController.navigate(HistoryRoute) },
                            onEmergencyStopAll = { viewModel.emergencyStopAll() }
                        )
                    }
                    composable<SessionsRoute> {
                        SessionsScreen(
                            sessions = allSessions,
                            defaultSettings = settings,
                            isNetworkAvailable = isNetworkAvailable,
                            browserLiveState = browserLiveState,
                            browserController = viewModel.browserController,
                            hasAnyActiveWork = hasAnyActiveWork,
                            onSaveSession = { id, name, url, interval, attempts, retry, maxDur, notify, auto, preserve ->
                                viewModel.saveSession(id, name, url, interval, attempts, retry, maxDur, notify, auto, preserve)
                            },
                            onStartSession = { viewModel.startSession(it) },
                            onStopSession = { viewModel.stopSession(it) },
                            onDeleteSession = { viewModel.deleteSession(it) },
                            onRequestSafeReload = { viewModel.requestSafeReload(it) },
                            onConfirmUnsafeReload = { id, allow -> viewModel.confirmUnsafeReload(id, allow) },
                            onOpenControlledUrl = { viewModel.openControlledBrowserUrl(it) },
                            onEmergencyStopAll = { viewModel.emergencyStopAll() }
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
                            onDeleteTask = { viewModel.deleteTask(it) },
                            onClearHistory = { viewModel.clearTaskHistory() },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            settings = settings,
                            connectionTestState = connectionTestState,
                            apiHealthState = apiHealthState,
                            isNetworkAvailable = isNetworkAvailable,
                            isAccessibilityEnabled = isAccessibilityEnabled,
                            securityFeedback = securityFeedback,
                            onClearSecurityFeedback = { viewModel.clearSecurityFeedback() },
                            onUpdateApiKey = { viewModel.updateApiKey(it) },
                            onUpdateBaseUrl = { viewModel.updateBaseUrl(it) },
                            onResetBaseUrl = { viewModel.resetBaseUrl() },
                            onSelectModel = { viewModel.selectModel(it) },
                            onTestConnection = { viewModel.testConnection() },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onUpdateBudgets = { req, tok, dur -> viewModel.updateBudgets(req, tok, dur) },
                            onUpdateRecoveryAndEfficiency = { retries, replans, stuck, ctx, warn, autoRes ->
                                viewModel.updateRecoveryAndEfficiencySettings(retries, replans, stuck, ctx, warn, autoRes)
                            },
                            onUpdateMonitoringDefaults = { interval, rec, delay, dur, notify, auto, preserve ->
                                viewModel.updateMonitoringDefaults(interval, rec, delay, dur, notify, auto, preserve)
                            },
                            onUpdateVoiceSettings = { enabled, mode ->
                                viewModel.updateVoiceSettings(enabled, mode)
                            },
                            onUpdateVoicePreferences = { enabled, prog, finalOnly, rate, bg ->
                                viewModel.updateVoicePreferences(enabled, prog, finalOnly, rate, bg)
                            },
                            isTtsSpeaking = isTtsSpeaking,
                            onStopSpeaking = { viewModel.stopSpeaking() },
                            onUpdateAgentSafetySettings = { maxIter, linkPref, askPlans, fallback ->
                                viewModel.updateAgentSafetySettings(maxIter, linkPref, askPlans, fallback)
                            },
                            onUpdateAccessibilityAllowlist = { viewModel.updateAccessibilityAllowlist(it) },
                            onUpdateDailyUsageCaps = { reqCap, tokCap ->
                                viewModel.updateDailyUsageCaps(reqCap, tokCap)
                            },
                            onExportSettingsJson = { viewModel.exportSettingsJsonWithoutSecrets() },
                            onImportSettingsJson = { viewModel.importSettingsJson(it) },
                            onRerunOnboarding = {
                                viewModel.updateOnboardingState(false, 0)
                                navController.navigate(OnboardingRoute)
                            },
                            onUpdateNotificationSettings = { enabled, att, comp, mon ->
                                viewModel.updateNotificationSettings(enabled, att, comp, mon)
                            },
                            companionStatus = companionStatus,
                            pairedDeviceCount = pairedDevices.count { !it.isRevoked },
                            onUpdateCompanionSettings = { enabled, allowLan, port, hours ->
                                viewModel.updateCompanionSettings(enabled, allowLan, port, hours)
                            },
                            onOpenCompanion = { navController.navigate(CompanionRoute) },
                            onClearApiKey = { viewModel.clearApiKey() },
                            onClearTaskHistory = { viewModel.clearTaskHistory() },
                            onClearBrowserData = { viewModel.clearBrowserData() },
                            onOpenAccessibilitySetup = { navController.navigate(AccessibilitySetupRoute) },
                            onOpenBatterySettings = { navController.navigate(BatterySettingsRoute) },
                            onOpenSessions = { navigateTab(SessionsRoute) },
                            onOpenUsage = { navController.navigate(UsageRoute) },
                            onOpenDiagnostics = { navController.navigate(AboutDiagnosticsRoute) }
                        )
                    }
                    composable<CompanionRoute> {
                        CompanionScreen(
                            settings = settings,
                            companionStatus = companionStatus,
                            pairingChallenge = activePairingChallenge,
                            pairedDevices = pairedDevices,
                            latestPageContext = latestCompanionPageContext,
                            onToggleEnabled = { enabled ->
                                viewModel.updateCompanionSettings(
                                    enabled,
                                    settings.companionAllowLan,
                                    settings.companionPort,
                                    settings.companionSessionHours
                                )
                            },
                            onToggleAllowLan = { allowLan ->
                                viewModel.updateCompanionSettings(
                                    settings.companionEnabled,
                                    allowLan,
                                    settings.companionPort,
                                    settings.companionSessionHours
                                )
                            },
                            onGeneratePairingCode = { viewModel.generateCompanionPairingCode() },
                            onUpdateDeviceScopes = { id, scopes -> viewModel.updatePairedDeviceScopes(id, scopes) },
                            onDisconnectDevice = { viewModel.disconnectPairedDevice(it) },
                            onRevokeDevice = { viewModel.revokePairedDevice(it) },
                            onDeleteDevice = { viewModel.deletePairedDevice(it) },
                            onBack = if (!useRail) ({ navController.popBackStack() }) else null
                        )
                    }
                    composable<UsageRoute> {
                        UsageScreen(
                            settings = settings,
                            dailySummaries = dailyUsageSummaries,
                            taskSummaries = taskUsageSummaries,
                            apiHealthState = apiHealthState,
                            isNetworkAvailable = isNetworkAvailable,
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onInspectTask = { id ->
                                viewModel.selectTask(id)
                                navigateTab(AgentRoute)
                            },
                            onPauseAllTasks = { viewModel.pauseAllTasks() },
                            hasActiveTasks = openTasks.any { it.status.isActive },
                            onBack = if (!useRail) ({ navController.popBackStack() }) else null
                        )
                    }
                    composable<AboutDiagnosticsRoute> {
                        AboutDiagnosticsScreen(
                            settings = settings,
                            apiHealthState = apiHealthState,
                            isNetworkAvailable = isNetworkAvailable,
                            isAccessibilityEnabled = isAccessibilityEnabled,
                            recentRecoveryEvents = recentRecoveryEvents,
                            recentLogs = recentLogs,
                            onExportRedactedLogs = { viewModel.exportRedactedLogs() },
                            onClearBufferedLogs = { viewModel.clearBufferedLogs() },
                            onClearCooldown = { viewModel.clearRateLimitCooldown() },
                            onOpenSettings = { navigateTab(SettingsRoute) },
                            lastCrashReport = lastCrashReport,
                            onClearCrashReport = {
                                viewModel.clearLastCrashReport(context)
                                lastCrashReport = null
                            },
                            onBack = if (!useRail) ({ navController.popBackStack() }) else null
                        )
                    }
                    composable<AccessibilitySetupRoute> {
                        AccessibilitySetupScreen(
                            isServiceEnabled = isAccessibilityEnabled,
                            onRefreshStatus = { viewModel.refreshAccessibilityStatus() },
                            onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings() },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable<BatterySettingsRoute> {
                        BatterySettingsScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
