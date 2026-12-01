package com.example

import android.content.Context
import com.example.accessibility.AccessibilityController
import com.example.accessibility.AndroidAccessibilityController
import com.example.accessibility.AndroidAppLauncher
import com.example.accessibility.AppLauncher
import com.example.agent.AgentEngine
import com.example.agent.ContextManager
import com.example.ai.GlobalRateLimitCoordinator
import com.example.ai.LlmClient
import com.example.ai.NvidiaOpenAiClient
import com.example.ai.RetryPolicy
import com.example.browser.BrowserController
import com.example.browser.WebViewBrowserController
import com.example.companion.CompanionGateway
import com.example.companion.CompanionSessionKeyStore
import com.example.companion.EncryptedCompanionKeyStore
import com.example.companion.HybridBrowserController
import com.example.data.NemoDatabase
import com.example.data.PairedDeviceRepository
import com.example.data.RecoveryRepository
import com.example.data.SessionRepository
import com.example.data.TaskRepository
import com.example.data.UsageRepository
import com.example.recovery.RecoveryEngine
import com.example.recovery.StuckTaskWatchdog
import com.example.service.AgentNotificationHelper
import com.example.service.AndroidRateLimitResumeScheduler
import com.example.service.AndroidServiceController
import com.example.service.AndroidSessionWorkScheduler
import com.example.settings.EncryptedSettingsStore
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import com.example.tasks.SessionMonitorManager
import com.example.tasks.TaskCoordinator
import com.example.tools.AndroidUrlLauncher
import com.example.tools.ToolRegistry
import com.example.voice.AndroidSpeechInputController
import com.example.voice.AndroidVoiceOutputController
import com.example.voice.VoiceInputController
import com.example.voice.VoiceOutputController
import kotlinx.serialization.json.Json

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val safeLogger: SafeLogger = SafeLogger()

    val settingsStore: SettingsStore = EncryptedSettingsStore(
        context = appContext,
        safeLogger = safeLogger,
        json = json
    )

    val database: NemoDatabase = NemoDatabase.build(appContext)

    val taskRepository: TaskRepository = TaskRepository(
        taskDao = database.taskDao(),
        stepDao = database.stepDao(),
        checkpointDao = database.checkpointDao(),
        eventDao = database.eventDao()
    )

    val sessionRepository: SessionRepository = SessionRepository(
        sessionDao = database.browserSessionDao()
    )

    val recoveryRepository: RecoveryRepository = RecoveryRepository(
        recoveryEventDao = database.recoveryEventDao()
    )

    val usageRepository: UsageRepository = UsageRepository(
        usageRecordDao = database.usageRecordDao()
    )

    val pairedDeviceRepository: PairedDeviceRepository = PairedDeviceRepository(
        dao = database.pairedDeviceDao(),
        json = json
    )

    val companionKeyStore: CompanionSessionKeyStore = EncryptedCompanionKeyStore(
        context = appContext,
        logger = safeLogger
    )

    val recoveryEngine: RecoveryEngine = RecoveryEngine(
        recoveryRepository = recoveryRepository,
        logger = safeLogger
    )

    val stuckTaskWatchdog: StuckTaskWatchdog = StuckTaskWatchdog()

    val rateLimitCoordinator: GlobalRateLimitCoordinator = GlobalRateLimitCoordinator()

    val rateLimitResumeScheduler = AndroidRateLimitResumeScheduler(appContext)

    val notificationHelper: AgentNotificationHelper = AgentNotificationHelper(
        context = appContext,
        settingsProvider = { settingsStore.settings.value }
    )

    val accessibilityController: AccessibilityController = AndroidAccessibilityController(
        context = appContext,
        allowedPackagesProvider = { settingsStore.settings.value.accessibilityAllowlistPackages }
    )

    val appLauncher: AppLauncher = AndroidAppLauncher(appContext)

    val webViewBrowserController: BrowserController = WebViewBrowserController(
        context = appContext,
        logger = safeLogger,
        json = json
    )

    val serviceController = AndroidServiceController(appContext)

    val companionGateway: CompanionGateway = CompanionGateway(
        deviceRepository = pairedDeviceRepository,
        keyStore = companionKeyStore,
        settingsStore = settingsStore,
        taskRepository = taskRepository,
        sessionRepository = sessionRepository,
        logger = safeLogger,
        json = json,
        taskCoordinatorProvider = { taskCoordinator }
    )

    val browserController: BrowserController = HybridBrowserController(
        webViewFallback = webViewBrowserController,
        companionGateway = companionGateway,
        allowWebViewFallbackProvider = { settingsStore.settings.value.companionAllowWebViewFallback }
    )

    val voiceInputController: VoiceInputController = AndroidSpeechInputController(
        context = appContext,
        logger = safeLogger
    )

    val voiceOutputController: VoiceOutputController = AndroidVoiceOutputController(
        context = appContext,
        logger = safeLogger,
        spokenEventDao = database.spokenEventDao()
    )

    val contextManager: ContextManager = ContextManager(
        usageRepository = usageRepository,
        logger = safeLogger
    )

    val llmClient: LlmClient = NvidiaOpenAiClient(
        json = json,
        retryPolicy = RetryPolicy(),
        logger = safeLogger,
        rateLimitCoordinator = rateLimitCoordinator
    )

    val toolRegistry: ToolRegistry = ToolRegistry.createFullRegistry(
        urlLauncher = AndroidUrlLauncher(
            context = appContext,
            preferenceProvider = { settingsStore.settings.value.openLinksIn },
            browserControllerProvider = { browserController }
        ),
        accessibilityController = accessibilityController,
        appLauncher = appLauncher,
        browserController = browserController,
        companionGateway = companionGateway
    )

    val agentEngine: AgentEngine = AgentEngine(
        llmClient = llmClient,
        toolRegistry = toolRegistry,
        taskRepository = taskRepository,
        notificationSink = notificationHelper,
        logger = safeLogger,
        json = json,
        recoveryEngine = recoveryEngine,
        contextManager = contextManager,
        usageRepository = usageRepository,
        rateLimitCoordinator = rateLimitCoordinator,
        rateLimitResumeScheduler = rateLimitResumeScheduler,
        stuckWatchdog = stuckTaskWatchdog,
        voiceOutput = voiceOutputController,
        browserController = browserController
    )

    val taskCoordinator: TaskCoordinator = TaskCoordinator(
        taskRepository = taskRepository,
        agentEngine = agentEngine,
        settingsStore = settingsStore,
        serviceController = serviceController,
        logger = safeLogger,
        recoveryEngine = recoveryEngine
    )

    val sessionWorkScheduler = AndroidSessionWorkScheduler(appContext)

    val sessionMonitorManager: SessionMonitorManager = SessionMonitorManager(
        context = appContext,
        sessionRepository = sessionRepository,
        browserController = browserController,
        notificationSink = notificationHelper,
        serviceController = serviceController,
        workScheduler = sessionWorkScheduler,
        logger = safeLogger,
        recoveryEngine = recoveryEngine
    )
}
