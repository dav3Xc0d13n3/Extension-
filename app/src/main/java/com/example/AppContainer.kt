package com.example

import android.content.Context
import com.example.agent.AgentEngine
import com.example.ai.LlmClient
import com.example.ai.NvidiaOpenAiClient
import com.example.ai.RetryPolicy
import com.example.data.NemoDatabase
import com.example.data.TaskRepository
import com.example.service.AgentNotificationHelper
import com.example.service.AndroidServiceController
import com.example.settings.EncryptedSettingsStore
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import com.example.tasks.TaskCoordinator
import com.example.tools.AndroidUrlLauncher
import com.example.tools.ToolRegistry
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

    val notificationHelper: AgentNotificationHelper = AgentNotificationHelper(appContext)

    val toolRegistry: ToolRegistry = ToolRegistry.createStage1Registry(
        urlLauncher = AndroidUrlLauncher(appContext)
    )

    val llmClient: LlmClient = NvidiaOpenAiClient(
        json = json,
        retryPolicy = RetryPolicy(),
        logger = safeLogger
    )

    val agentEngine: AgentEngine = AgentEngine(
        llmClient = llmClient,
        toolRegistry = toolRegistry,
        taskRepository = taskRepository,
        notificationSink = notificationHelper,
        logger = safeLogger,
        json = json
    )

    val serviceController = AndroidServiceController(appContext)

    val taskCoordinator: TaskCoordinator = TaskCoordinator(
        taskRepository = taskRepository,
        agentEngine = agentEngine,
        settingsStore = settingsStore,
        serviceController = serviceController,
        logger = safeLogger,
        json = json
    )
}
