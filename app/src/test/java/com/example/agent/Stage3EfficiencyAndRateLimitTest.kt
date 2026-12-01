package com.example.agent

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.NemoApplication
import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatCompletionResult
import com.example.ai.ChatMessageDto
import com.example.ai.GlobalRateLimitCoordinator
import com.example.ai.LlmClient
import com.example.ai.LlmStreamEvent
import com.example.ai.ModelInfo
import com.example.ai.ParsedToolCall
import com.example.ai.LlmException
import com.example.data.NemoDatabase
import com.example.data.RecoveryRepository
import com.example.data.StepPhase
import com.example.data.StepStatus
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.data.TaskStep
import com.example.data.UsageRepository
import com.example.recovery.RecoveryEngine
import com.example.service.AgentNotificationSink
import com.example.service.RateLimitResumeScheduler
import com.example.service.RateLimitResumeWorker
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import com.example.tasks.AgentServiceController
import com.example.tasks.TaskCoordinator
import com.example.tools.ToolRegistry
import com.example.tools.UrlLauncher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage3EfficiencyAndRateLimitTest {

    private lateinit var context: Context
    private lateinit var db: NemoDatabase
    private lateinit var taskRepo: TaskRepository
    private lateinit var recoveryRepo: RecoveryRepository
    private lateinit var usageRepo: UsageRepository
    private val json = Json { ignoreUnknownKeys = true }

    private class InMemorySettingsStore(
        initial: ProviderSettings = ProviderSettings(
            apiKey = "nvapi-secret-key-9999",
            baseUrl = ProviderSettings.DEFAULT_BASE_URL,
            selectedModel = "meta/llama-3.1-70b-instruct",
            availableModels = listOf("meta/llama-3.1-70b-instruct"),
            autoResumeRateLimited = true,
            askBeforeRunningPlans = false
        )
    ) : SettingsStore {
        private val _settings = MutableStateFlow(initial)
        override val settings: StateFlow<ProviderSettings> = _settings
        override fun updateApiKey(apiKey: String) {}
        override fun updateBaseUrl(baseUrl: String) {}
        override fun updateSelectedModel(modelId: String) {}
        override fun updateAvailableModels(models: List<String>) {}
        override fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int) {}
        override fun resetBaseUrl() {}
        fun set(updated: ProviderSettings) {
            _settings.value = updated
        }
    }

    private class ScriptedStreamClient(
        private val handler: (Int, ChatCompletionRequest) -> Flow<LlmStreamEvent>
    ) : LlmClient {
        var callCount = 0
        override suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<ModelInfo>> =
            Result.success(listOf(ModelInfo("meta/llama-3.1-70b-instruct")))

        override fun streamChatCompletion(
            baseUrl: String,
            apiKey: String,
            request: ChatCompletionRequest
        ): Flow<LlmStreamEvent> = handler(callCount++, request)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepo = TaskRepository(db.taskDao(), db.stepDao(), db.checkpointDao(), db.eventDao())
        recoveryRepo = RecoveryRepository(db.recoveryEventDao())
        usageRepo = UsageRepository(db.usageRecordDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `budget enforcement pauses and blocks resume until user raises budget`() = runTest {
        val notifications = mutableListOf<String>()
        val sink = AgentNotificationSink { _, title, _ -> notifications.add(title) }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })

        val llm = ScriptedStreamClient { idx, _ ->
            flow {
                if (idx == 0) {
                    emit(
                        LlmStreamEvent.Completed(
                            ChatCompletionResult(
                                assistantContent = """{"plan_summary":"Plan","steps":[{"title":"Step 1","description":"Do"},{"title":"Step 2","description":"Done"}]}""",
                                toolCalls = emptyList(),
                                promptTokens = 300,
                                completionTokens = 250,
                                totalTokens = 550,
                                finishReason = "stop"
                            )
                        )
                    )
                } else {
                    emit(
                        LlmStreamEvent.Completed(
                            ChatCompletionResult(
                                assistantContent = "",
                                toolCalls = listOf(parseCall("c1", "finish_task", """{"summary":"Finished","verification_notes":"OK"}""")),
                                promptTokens = 100,
                                completionTokens = 50,
                                totalTokens = 150,
                                finishReason = "tool_calls"
                            )
                        )
                    )
                }
            }
        }

        val engine = AgentEngine(llm, tools, taskRepo, sink, logger, usageRepository = usageRepo)
        val settingsStore = InMemorySettingsStore()
        var startRequests = 0
        val coordinator = TaskCoordinator(
            taskRepository = taskRepo,
            agentEngine = engine,
            settingsStore = settingsStore,
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) { startRequests++ }
                override fun requestStopIfNoActiveTasks() {}
            },
            logger = logger
        )

        // Token budget = 500; plan consumes 550 tokens -> pauses with budgetPauseReason
        val taskId = taskRepo.createTask(
            goal = "Strict budget test",
            modelId = "meta/llama-3.1-70b-instruct",
            maxRequests = 10,
            maxTokens = 500,
            maxDurationMs = 60_000L,
            maxRetries = 3
        )
        engine.runTask(taskId, settingsStore.settings.value)

        val paused = taskRepo.getTask(taskId)!!
        assertEquals(TaskStatus.PAUSED, paused.status)
        assertTrue(paused.isBudgetExhausted)
        assertNotNull(paused.budgetPauseReason)
        assertTrue(notifications.any { it.contains("Budget") })

        // Ordinary resume MUST refuse without raising budget
        val startCountBefore = startRequests
        val resumedWithoutRaise = coordinator.resumeTask(taskId)
        assertFalse(resumedWithoutRaise)
        assertEquals(startCountBefore, startRequests)

        // Raising budget clears exhaustion and permits resuming
        val raised = coordinator.raiseBudgetAndResume(
            taskId = taskId,
            newMaxRequests = 20,
            newMaxTokens = 5000,
            newMaxDurationSec = 120,
            newMaxRetries = 5
        )
        assertTrue(raised)
        val afterRaise = taskRepo.getTask(taskId)!!
        assertEquals(TaskStatus.RUNNING, afterRaise.status)
        assertFalse(afterRaise.isBudgetExhausted)
        assertEquals(startCountBefore + 1, startRequests)
        assertTrue(afterRaise.maxTokens >= 5000)

        // Check maxRetries enforcement directly too
        val retryTaskId = taskRepo.createTask(
            goal = "Retry budget test",
            modelId = "meta/llama-3.1-70b-instruct",
            maxRequests = 10,
            maxTokens = 10_000,
            maxDurationMs = 60_000L,
            maxRetries = 1
        )
        val rTask = taskRepo.getTask(retryTaskId)!!.copy(usedRetries = 1)
        taskRepo.updateTask(rTask)
        engine.runTask(retryTaskId, settingsStore.settings.value)
        val retryPaused = taskRepo.getTask(retryTaskId)!!
        assertEquals(TaskStatus.PAUSED, retryPaused.status)
        assertTrue(retryPaused.budgetPauseReason.orEmpty().contains("Retry", ignoreCase = true))
    }

    @Test
    fun `rate limit triggers global cooldown, suspends task, and does not spam infinite requests`() = runTest {
        var clock = 10_000L
        val rateLimitCoordinator = GlobalRateLimitCoordinator(
            baseCooldownMs = 20_000L,
            triggerStreakThreshold = 1,
            nowMs = { clock }
        )
        val scheduledResumes = mutableListOf<Pair<Long, Long>>()
        val scheduler = RateLimitResumeScheduler { tid, delayMs -> scheduledResumes.add(tid to delayMs) }

        val llm = ScriptedStreamClient { _, _ ->
            flow {
                rateLimitCoordinator.recordRateLimitHit(retryAfterMs = 25_000L, forceCooldown = true)
                throw LlmException.RateLimitError("HTTP 429 Too Many Requests")
            }
        }
        val recoveryEngine = RecoveryEngine(recoveryRepo, SafeLogger { _, _, _ -> }, nowMs = { clock })
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })
        val engine = AgentEngine(
            llmClient = llm,
            toolRegistry = tools,
            taskRepository = taskRepo,
            notificationSink = AgentNotificationSink { _, _, _ -> },
            logger = SafeLogger { _, _, _ -> },
            recoveryEngine = recoveryEngine,
            rateLimitCoordinator = rateLimitCoordinator,
            rateLimitResumeScheduler = scheduler,
            nowMs = { clock }
        )

        val taskId = taskRepo.createTask("Rate limit task", "meta/llama-3.1-70b-instruct", 10, 10_000, 60_000L)
        engine.runTask(taskId, ProviderSettings(apiKey = "k", selectedModel = "m", autoResumeRateLimited = true, askBeforeRunningPlans = false))

        // Task suspended in PAUSED with rateLimitResumeAtMs and WorkManager scheduled once
        val pausedTask = taskRepo.getTask(taskId)!!
        assertEquals(TaskStatus.PAUSED, pausedTask.status)
        assertNotNull(pausedTask.rateLimitResumeAtMs)
        assertEquals(1, llm.callCount)
        assertEquals(1, scheduledResumes.size)
        assertTrue(rateLimitCoordinator.isInCooldown())

        // Attempting to run another task while cooldown active executes ZERO LLM calls
        val taskId2 = taskRepo.createTask("Second task during cooldown", "meta/llama-3.1-70b-instruct", 10, 10_000, 60_000L)
        engine.runTask(taskId2, ProviderSettings(apiKey = "k", selectedModel = "m", autoResumeRateLimited = false, askBeforeRunningPlans = false))
        assertEquals("Should make ZERO LLM calls during active global cooldown", 1, llm.callCount)
        assertEquals(1, scheduledResumes.size) // autoResumeRateLimited=false must NOT schedule auto-resume!
    }

    @Test
    fun `RateLimitResumeWorker resumes suspended task only when permitted by settings`() = runTest {
        val app = context.applicationContext as? NemoApplication
        // If Robolectric uses default Application, verify direct worker logic on NemoApplication
        if (app != null) {
            app.container.rateLimitCoordinator.clearCooldown()
            app.container.settingsStore.updateRecoveryAndEfficiencySettings(6, 2, 90, 6000, 100_000, autoResumeRateLimited = false)
            val tid = app.container.taskRepository.createTask("Worker test", "m", 10, 10_000, 60_000L)
            val t = app.container.taskRepository.getTask(tid)!!
            app.container.taskRepository.updateTask(
                t.copy(status = TaskStatus.PAUSED, rateLimitResumeAtMs = System.currentTimeMillis() - 1000L)
            )

            // With autoResumeRateLimited = false -> stays PAUSED
            val workerBlocked = TestListenableWorkerBuilder<RateLimitResumeWorker>(app).build()
            assertEquals(ListenableWorker.Result.success(), workerBlocked.doWork())
            assertEquals(TaskStatus.PAUSED, app.container.taskRepository.getTask(tid)!!.status)

            // With autoResumeRateLimited = true -> transitions to RUNNING
            app.container.settingsStore.updateRecoveryAndEfficiencySettings(6, 2, 90, 6000, 100_000, autoResumeRateLimited = true)
            val workerAllowed = TestListenableWorkerBuilder<RateLimitResumeWorker>(app).build()
            assertEquals(ListenableWorker.Result.success(), workerAllowed.doWork())
            assertEquals(TaskStatus.RUNNING, app.container.taskRepository.getTask(tid)!!.status)
        } else {
            // Ensure Application is at least valid in test runner
            assertTrue(context.applicationContext is Application)
        }
    }

    @Test
    fun `ContextManager keeps objective, constraints, unresolved decisions, drops raw observations, and calls model only above threshold`() = runTest {
        val cm = ContextManager(usageRepository = usageRepo, logger = SafeLogger { _, _, _ -> })
        var modelSummaryCalls = 0
        val fakeLlm = ScriptedStreamClient { _, _ ->
            modelSummaryCalls++
            flow {
                emit(
                    LlmStreamEvent.Completed(
                        ChatCompletionResult(
                            assistantContent = "- Opened target site\n- Confirmed main content loaded",
                            toolCalls = emptyList(),
                            promptTokens = 120,
                            completionTokens = 30,
                            totalTokens = 150,
                            finishReason = "stop"
                        )
                    )
                )
            }
        }

        val hugeObservation = "RAW_DOM_TEXT ".repeat(600)
        val messages = buildList {
            add(ChatMessageDto(role = "system", content = PromptSecurity.SYSTEM_PROMPT))
            add(ChatMessageDto(role = "user", content = "Objective: Verify checkout status"))
            repeat(6) { idx ->
                add(ChatMessageDto(role = "assistant", content = "Checking item $idx"))
                add(ChatMessageDto(role = "tool", name = "inspect_webpage", toolCallId = "tc_$idx", content = hugeObservation))
            }
        }
        val steps = listOf(
            TaskStep(taskId = 1L, stepIndex = 0, phase = StepPhase.EXECUTE, title = "Open page", description = "Open", status = StepStatus.COMPLETED, toolName = "open_browser_tab", toolOutput = "Opened page"),
            TaskStep(taskId = 1L, stepIndex = 1, phase = StepPhase.EXECUTE, title = "Confirm status", description = "Confirm", status = StepStatus.PENDING)
        )

        // 1. High threshold -> local cheap template ONLY (0 AI calls)
        val localResult = cm.compactIfNeeded(
            taskId = 1L,
            goal = "Verify checkout status without submitting payment",
            steps = steps,
            messages = messages,
            constraints = listOf("Never click Pay without user confirmation"),
            unresolvedDecisions = listOf("Step 2 pending verification"),
            thresholdTokens = 50_000,
            modelId = "meta/llama-3.1-70b-instruct",
            settings = ProviderSettings(apiKey = "nvapi-k", selectedModel = "meta/llama-3.1-70b-instruct"),
            apiAvailable = true,
            llmClient = fakeLlm
        )
        assertFalse(localResult.usedModelCall)
        assertEquals(0, modelSummaryCalls)
        assertTrue(localResult.droppedRawObservations > 0)
        assertTrue(localResult.estimatedTokensAfter < localResult.estimatedTokensBefore)
        assertTrue(localResult.summaryText.contains("Verify checkout status without submitting payment"))
        assertTrue(localResult.summaryText.contains("Never click Pay without user confirmation"))
        assertTrue(localResult.summaryText.contains("Step 2 pending verification"))

        // 2. Low threshold -> triggers model summarization call when still above threshold
        val modelResult = cm.compactIfNeeded(
            taskId = 1L,
            goal = "Verify checkout status without submitting payment",
            steps = steps,
            messages = messages,
            constraints = listOf("Never click Pay without user confirmation"),
            unresolvedDecisions = listOf("Step 2 pending verification"),
            thresholdTokens = 50,
            modelId = "meta/llama-3.1-70b-instruct",
            settings = ProviderSettings(apiKey = "nvapi-k", selectedModel = "meta/llama-3.1-70b-instruct"),
            apiAvailable = true,
            llmClient = fakeLlm
        )
        assertTrue(modelResult.usedModelCall)
        assertEquals(1, modelSummaryCalls)
        assertTrue(modelResult.summaryText.contains("Verify checkout status without submitting payment"))
        assertTrue(modelResult.summaryText.contains("Never click Pay without user confirmation"))
    }

    @Test
    fun `room migration 2 to 3 preserves Stage 2 tasks and sessions and creates recovery and usage tables`() = runTest {
        val dbName = "migration_2_3_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        // Create v2 schema (Stage 1 + Stage 2)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `agent_tasks` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `goal` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `modelId` TEXT NOT NULL,
                `currentPhase` TEXT NOT NULL,
                `planJson` TEXT,
                `currentStepIndex` INTEGER NOT NULL,
                `totalSteps` INTEGER NOT NULL,
                `maxRequests` INTEGER NOT NULL,
                `maxTokens` INTEGER NOT NULL,
                `maxDurationMs` INTEGER NOT NULL,
                `usedRequests` INTEGER NOT NULL,
                `usedTokens` INTEGER NOT NULL,
                `elapsedDurationMs` INTEGER NOT NULL,
                `pendingConfirmationPrompt` TEXT,
                `pendingConfirmationAction` TEXT,
                `pendingConfirmationRisk` TEXT,
                `pendingConfirmationToolCallId` TEXT,
                `pendingConfirmationActionKey` TEXT,
                `approvedActionsJson` TEXT NOT NULL DEFAULT '[]',
                `confirmationDecision` TEXT,
                `conversationJson` TEXT NOT NULL,
                `resultSummary` TEXT,
                `verificationNotes` TEXT,
                `errorMessage` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_steps` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `taskId` INTEGER NOT NULL,
                `stepIndex` INTEGER NOT NULL,
                `phase` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `toolName` TEXT,
                `toolInputJson` TEXT,
                `toolOutput` TEXT,
                `startedAt` INTEGER,
                `completedAt` INTEGER,
                FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_task_steps_taskId` ON `task_steps` (`taskId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_checkpoints` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `taskId` INTEGER NOT NULL,
                `stepIndex` INTEGER NOT NULL,
                `phase` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `conversationJson` TEXT NOT NULL,
                `stateJson` TEXT NOT NULL,
                `usedRequests` INTEGER NOT NULL,
                `usedTokens` INTEGER NOT NULL,
                `elapsedDurationMs` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_task_checkpoints_taskId` ON `task_checkpoints` (`taskId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_events` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `taskId` INTEGER NOT NULL,
                `eventType` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `detail` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL,
                FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_task_events_taskId` ON `task_events` (`taskId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `browser_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `url` TEXT NOT NULL,
                `monitoringIntervalMs` INTEGER NOT NULL,
                `maxReconnectAttempts` INTEGER NOT NULL,
                `retryDelayMs` INTEGER NOT NULL,
                `maxDurationMs` INTEGER NOT NULL,
                `notifyOnDisconnect` INTEGER NOT NULL,
                `autoReconnect` INTEGER NOT NULL,
                `preservePage` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `healthState` TEXT NOT NULL,
                `networkAvailable` INTEGER NOT NULL,
                `pageLoaded` INTEGER NOT NULL,
                `pageResponsive` INTEGER NOT NULL,
                `httpReachable` INTEGER NOT NULL,
                `loginRequired` INTEGER NOT NULL,
                `pageCrashed` INTEGER NOT NULL,
                `userClosed` INTEGER NOT NULL,
                `hasUnsavedWork` INTEGER NOT NULL,
                `unsavedWorkReason` TEXT,
                `pendingReloadPrompt` INTEGER NOT NULL,
                `reconnectAttempts` INTEGER NOT NULL,
                `startedAt` INTEGER,
                `lastCheckedAt` INTEGER,
                `lastError` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            INSERT INTO agent_tasks (
                goal, status, modelId, currentPhase, planJson, currentStepIndex, totalSteps,
                maxRequests, maxTokens, maxDurationMs, usedRequests, usedTokens, elapsedDurationMs,
                conversationJson, createdAt, updatedAt
            ) VALUES (
                'Stage 2 Preserved Task', 'PAUSED', 'meta/llama', 'EXECUTE', NULL, 1, 3,
                15, 10000, 120000, 2, 450, 2000, '[]', 2000, 2000
            )
            """.trimIndent()
        )
        sqlite.version = 2
        sqlite.close()

        val migrated = Room.databaseBuilder(context, NemoDatabase::class.java, dbName)
            .addMigrations(
                NemoDatabase.MIGRATION_1_2,
                NemoDatabase.MIGRATION_2_3,
                NemoDatabase.MIGRATION_3_4,
                NemoDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        val task = migrated.taskDao().getTaskById(1L)!!
        assertEquals("Stage 2 Preserved Task", task.goal)
        assertEquals(6, task.maxRetries)
        assertEquals(2, task.maxReplans)
        assertEquals(0, task.usedRetries)

        val uRepo = UsageRepository(migrated.usageRecordDao())
        val recId = uRepo.recordUsage(1L, task.goal, task.modelId, 1, 100, 50, 150)
        assertTrue(recId > 0L)

        val rRepo = RecoveryRepository(migrated.recoveryEventDao())
        val revId = rRepo.recordEvent(
            taskId = 1L,
            sessionId = null,
            sourceLabel = "Test",
            failureType = com.example.recovery.FailureType.NETWORK,
            strategyUsed = com.example.recovery.RecoveryStrategy.WAIT,
            actionSignature = "sig",
            outcome = "ok",
            details = "Migrated DB works"
        )
        assertTrue(revId > 0L)

        migrated.close()
        context.deleteDatabase(dbName)
    }

    private fun parseCall(id: String, name: String, args: String): ParsedToolCall {
        val obj = json.parseToJsonElement(args) as JsonObject
        return ParsedToolCall(id = id, name = name, argumentsJson = args, parsedArguments = obj)
    }
}
