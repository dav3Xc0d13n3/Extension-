package com.example.agent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatCompletionResult
import com.example.ai.LlmClient
import com.example.ai.LlmStreamEvent
import com.example.ai.ModelInfo
import com.example.ai.ParsedToolCall
import com.example.data.NemoDatabase
import com.example.data.StepPhase
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.service.AgentNotificationSink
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
class AgentPersistenceAndLifecycleTest {

    private lateinit var db: NemoDatabase
    private lateinit var repository: TaskRepository
    private val json = Json { ignoreUnknownKeys = true }

    private class FakeSettingsStore : SettingsStore {
        private val _settings = MutableStateFlow(
            ProviderSettings(
                apiKey = "nvapi-test-1234",
                baseUrl = ProviderSettings.DEFAULT_BASE_URL,
                selectedModel = "test/model",
                availableModels = listOf("test/model"),
                askBeforeRunningPlans = false
            )
        )
        override val settings: StateFlow<ProviderSettings> = _settings
        override fun updateApiKey(apiKey: String) {}
        override fun updateBaseUrl(baseUrl: String) {}
        override fun updateSelectedModel(modelId: String) {}
        override fun updateAvailableModels(models: List<String>) {}
        override fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int) {}
        override fun resetBaseUrl() {}
    }

    private class ScriptedLlmClient(
        private val script: (Int, ChatCompletionRequest) -> ChatCompletionResult
    ) : LlmClient {
        var callCount = 0
        val requests = mutableListOf<ChatCompletionRequest>()

        override suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<ModelInfo>> =
            Result.success(listOf(ModelInfo("test/model")))

        override fun streamChatCompletion(
            baseUrl: String,
            apiKey: String,
            request: ChatCompletionRequest
        ): Flow<LlmStreamEvent> = flow {
            val idx = callCount++
            requests.add(request)
            val result = script(idx, request)
            if (result.assistantContent.isNotEmpty()) {
                emit(LlmStreamEvent.ContentDelta(result.assistantContent))
            }
            emit(LlmStreamEvent.Completed(result))
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TaskRepository(db.taskDao(), db.stepDao(), db.checkpointDao(), db.eventDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `task resumes from last checkpoint after simulated process kill without replanning`() = runTest {
        val notifications = mutableListOf<Pair<String, String>>()
        val sink = AgentNotificationSink { _, title, msg -> notifications.add(title to msg) }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(
            urlLauncher = UrlLauncher { true },
            waitSleepFn = { }
        )

        val taskId = repository.createTask(
            goal = "Test resume",
            modelId = "test/model",
            maxRequests = 10,
            maxTokens = 10000,
            maxDurationMs = 60_000L
        )

        // First process: runs PLAN -> EXECUTE (save_checkpoint) -> pauses on 3rd turn
        lateinit var engine1WithPause: AgentEngine
        val pausingLlm = ScriptedLlmClient { idx, _ ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Test plan","steps":[{"title":"Save state","description":"Save checkpoint"},{"title":"Complete","description":"Finish"}]}""",
                    toolCalls = emptyList(),
                    promptTokens = 50,
                    completionTokens = 40,
                    totalTokens = 90,
                    finishReason = "stop"
                )
                1 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(
                        parseCall("c1", "save_checkpoint", """{"summary":"Midway checkpoint"}""")
                    ),
                    promptTokens = 60,
                    completionTokens = 30,
                    totalTokens = 90,
                    finishReason = "tool_calls"
                )
                else -> {
                    // Simulate OS/user interruption right after checkpoint was saved
                    engine1WithPause.signalPause(taskId)
                    ChatCompletionResult(
                        assistantContent = "Interrupted",
                        toolCalls = emptyList(),
                        promptTokens = 10,
                        completionTokens = 5,
                        totalTokens = 15,
                        finishReason = "stop"
                    )
                }
            }
        }

        engine1WithPause = AgentEngine(pausingLlm, tools, repository, sink, logger)
        engine1WithPause.runTask(taskId, FakeSettingsStore().settings.value)

        val pausedTask = repository.getTask(taskId)!!
        assertEquals(TaskStatus.PAUSED, pausedTask.status)
        val checkpointBeforeKill = repository.getLatestCheckpoint(taskId)
        assertNotNull(checkpointBeforeKill)

        // Second process (recreated AgentEngine reading the same Room DB)
        val secondLlm = ScriptedLlmClient { idx, _ ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(
                        parseCall("c2", "finish_task", """{"summary":"Resumed and finished","verification_notes":"Checkpoint verified"}""")
                    ),
                    promptTokens = 70,
                    completionTokens = 30,
                    totalTokens = 100,
                    finishReason = "tool_calls"
                )
                else -> ChatCompletionResult(
                    assistantContent = """{"verified":true,"verification_notes":"Confirmed all plan steps completed after resume."}""",
                    toolCalls = emptyList(),
                    promptTokens = 80,
                    completionTokens = 25,
                    totalTokens = 105,
                    finishReason = "stop"
                )
            }
        }

        // Simulate status back to RUNNING as TaskCoordinator.resumeTask does
        repository.updateStatus(taskId, TaskStatus.RUNNING)
        val recreatedEngine = AgentEngine(secondLlm, tools, repository, sink, logger)
        recreatedEngine.runTask(taskId, FakeSettingsStore().settings.value)

        val finalTask = repository.getTask(taskId)!!
        assertEquals(TaskStatus.COMPLETED, finalTask.status)
        assertEquals("Resumed and finished", finalTask.resultSummary)
        // Crucial: secondLlm was called ONLY twice (EXECUTE finish_task + VERIFY), never replanned!
        assertEquals(2, secondLlm.callCount)
        assertTrue(secondLlm.requests[0].tools != null)
        val events = repository.getEvents(taskId)
        assertTrue(events.any { it.eventType == "RESUME" })
        assertTrue(events.any { it.eventType == "VERIFY" && it.title.contains("PASSED") })
    }

    @Test
    fun `cancelled task does not execute any LLM or tool calls`() = runTest {
        val sink = AgentNotificationSink { _, _, _ -> }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })

        val llm = ScriptedLlmClient { _, _ ->
            ChatCompletionResult("Should never run", emptyList(), 10, 10, 20, "stop")
        }
        val engine = AgentEngine(llm, tools, repository, sink, logger)
        val settingsStore = FakeSettingsStore()
        val coordinator = TaskCoordinator(
            taskRepository = repository,
            agentEngine = engine,
            settingsStore = settingsStore,
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            logger = logger
        )

        val taskId = coordinator.createAndStartTask("Should stay cancelled")
        coordinator.stopTask(taskId)

        // Attempt to run or resume the stopped task
        coordinator.resumeTask(taskId)
        engine.runTask(taskId, settingsStore.settings.value)

        val task = repository.getTask(taskId)!!
        assertEquals(TaskStatus.CANCELLED, task.status)
        assertEquals(0, llm.callCount)
    }

    @Test
    fun `task pauses and notifies when request budget is reached`() = runTest {
        val notifications = mutableListOf<Pair<String, String>>()
        val sink = AgentNotificationSink { _, title, msg -> notifications.add(title to msg) }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })

        val llm = ScriptedLlmClient { _, _ ->
            ChatCompletionResult(
                assistantContent = """{"plan_summary":"One step","steps":[{"title":"Step 1","description":"Do work"}]}""",
                toolCalls = emptyList(),
                promptTokens = 20,
                completionTokens = 20,
                totalTokens = 40,
                finishReason = "stop"
            )
        }
        val engine = AgentEngine(llm, tools, repository, sink, logger)
        val taskId = repository.createTask(
            goal = "Budget test",
            modelId = "test/model",
            maxRequests = 1,
            maxTokens = 10_000,
            maxDurationMs = 60_000L
        )

        engine.runTask(taskId, FakeSettingsStore().settings.value)

        val task = repository.getTask(taskId)!!
        assertEquals(TaskStatus.PAUSED, task.status)
        assertEquals(1, task.usedRequests)
        assertTrue(notifications.any { it.first.contains("Budget") })
        val events = repository.getEvents(taskId)
        assertTrue(events.any { it.eventType == "BUDGET" })
    }

    @Test
    fun `task is not completed if verify fails after finish_task`() = runTest {
        val sink = AgentNotificationSink { _, _, _ -> }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })

        val llm = ScriptedLlmClient { idx, _ ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Plan","steps":[{"title":"Work","description":"Do"}]}""",
                    toolCalls = emptyList(),
                    promptTokens = 20,
                    completionTokens = 20,
                    totalTokens = 40,
                    finishReason = "stop"
                )
                1 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(parseCall("c1", "finish_task", """{"summary":"Done","verification_notes":"Guess"}""")),
                    promptTokens = 20,
                    completionTokens = 20,
                    totalTokens = 40,
                    finishReason = "tool_calls"
                )
                2 -> ChatCompletionResult(
                    assistantContent = """{"verified":false,"verification_notes":"Missing evidence"}""",
                    toolCalls = emptyList(),
                    promptTokens = 20,
                    completionTokens = 20,
                    totalTokens = 40,
                    finishReason = "stop"
                )
                3 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(parseCall("c2", "finish_task", """{"summary":"Done properly","verification_notes":"Verified"}""")),
                    promptTokens = 20,
                    completionTokens = 20,
                    totalTokens = 40,
                    finishReason = "tool_calls"
                )
                else -> ChatCompletionResult(
                    assistantContent = """{"verified":true,"verification_notes":"All checks passed"}""",
                    toolCalls = emptyList(),
                    promptTokens = 20,
                    completionTokens = 20,
                    totalTokens = 40,
                    finishReason = "stop"
                )
            }
        }

        val engine = AgentEngine(llm, tools, repository, sink, logger)
        val taskId = repository.createTask("Verify gate", "test/model", 10, 10_000, 60_000L)
        engine.runTask(taskId, FakeSettingsStore().settings.value)

        val task = repository.getTask(taskId)!!
        assertEquals(TaskStatus.COMPLETED, task.status)
        assertEquals("Done properly", task.resultSummary)
        val verifyEvents = repository.getEvents(taskId).filter { it.eventType == "VERIFY" }
        assertEquals(2, verifyEvents.size)
        assertTrue(verifyEvents[0].title.contains("FAILED"))
        assertTrue(verifyEvents[1].title.contains("PASSED"))
    }

    private fun parseCall(id: String, name: String, args: String): ParsedToolCall {
        val obj = json.parseToJsonElement(args) as JsonObject
        return ParsedToolCall(id = id, name = name, argumentsJson = args, parsedArguments = obj)
    }
}
