package com.example.agent

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.accessibility.AndroidAccessibilityController
import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatCompletionResult
import com.example.ai.LlmClient
import com.example.ai.LlmStreamEvent
import com.example.ai.ModelInfo
import com.example.ai.ParsedToolCall
import com.example.browser.BrowserActionResult
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.browser.UnsavedWorkReport
import com.example.browser.WebPageSnapshot
import com.example.data.NemoDatabase
import com.example.data.StepPhase
import com.example.data.StepStatus
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.service.AgentNotificationSink
import com.example.settings.BrowserLinkPreference
import com.example.settings.CrashHandler
import com.example.settings.EncryptedSettingsStore
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.SettingsStore
import com.example.tasks.AgentServiceController
import com.example.tasks.TaskCoordinator
import com.example.tools.AndroidUrlLauncher
import com.example.tools.OpenUrlTool
import com.example.tools.RiskPolicy
import com.example.tools.SelectWebOptionTool
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolRegistry
import com.example.tools.UrlLaunchOutcome
import com.example.tools.UrlLauncher
import com.example.voice.AndroidVoiceOutputController
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FinalBuildHardeningTest {

    private lateinit var context: Context
    private lateinit var db: NemoDatabase
    private lateinit var taskRepo: TaskRepository
    private val json = Json { ignoreUnknownKeys = true }

    private class InMemorySettingsStore(
        initial: ProviderSettings = ProviderSettings(
            apiKey = "nvapi-hardening-secret-key-98765",
            baseUrl = ProviderSettings.DEFAULT_BASE_URL,
            selectedModel = "meta/llama-3.1-70b-instruct",
            availableModels = listOf("meta/llama-3.1-70b-instruct"),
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
    }

    private class ScriptedLlm(
        private val script: (Int, ChatCompletionRequest) -> ChatCompletionResult
    ) : LlmClient {
        var callCount = 0
        val requests = mutableListOf<ChatCompletionRequest>()

        override suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<ModelInfo>> =
            Result.success(listOf(ModelInfo("meta/llama-3.1-70b-instruct")))

        override fun streamChatCompletion(
            baseUrl: String,
            apiKey: String,
            request: ChatCompletionRequest
        ): Flow<LlmStreamEvent> = flow {
            val idx = callCount++
            requests.add(request)
            emit(LlmStreamEvent.Completed(script(idx, request)))
        }
    }

    private class StubBrowserController(
        private val openSuccess: Boolean = true
    ) : BrowserController {
        override val liveState: StateFlow<BrowserLiveState> = MutableStateFlow(BrowserLiveState())
        var openCalls = 0
        override suspend fun openUrl(url: String): BrowserActionResult {
            openCalls++
            return if (openSuccess) {
                BrowserActionResult(
                    success = true,
                    observed = "Opened $url",
                    snapshot = WebPageSnapshot(url = url, title = "Loaded $url", visibleTextSummary = "hello")
                )
            } else {
                BrowserActionResult(success = false, failureReason = "Failed to load $url", observed = "error")
            }
        }
        override suspend fun inspectPage(maxTextChars: Int) = BrowserActionResult(true, observed = "ok")
        override suspend fun findElement(query: String?, selector: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun fillInput(value: String, selector: String?, query: String?, submit: Boolean) = BrowserActionResult(true, observed = "ok")
        override suspend fun selectOption(optionValueOrText: String, selector: String?, query: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun click(selector: String?, query: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun scroll(direction: String, pixels: Int) = BrowserActionResult(true, observed = "ok")
        override suspend fun evaluateInPage(script: String) = BrowserActionResult(true, observed = "ok")
        override suspend fun checkUnsavedWork() = UnsavedWorkReport()
        override suspend fun pingPageResponsive(timeoutMs: Long) = true
        override suspend fun detectLoginRequiredHeuristic() = false
        override suspend fun reloadIfSafe(force: Boolean) = BrowserActionResult(true, observed = "ok")
        override suspend fun closeTabByUser() {}
        override fun attachToContainer(container: android.view.ViewGroup) {}
        override fun detachFromContainer(container: android.view.ViewGroup) {}
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskRepo = TaskRepository(db.taskDao(), db.stepDao(), db.checkpointDao(), db.eventDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun parseCall(id: String, name: String, argsJson: String): ParsedToolCall =
        ParsedToolCall(
            id = id,
            name = name,
            argumentsJson = argsJson,
            parsedArguments = json.parseToJsonElement(argsJson) as JsonObject
        )

    @Test
    fun `A1 duplicate tool guard runs open_url once, marks step COMPLETED immediately, and ends task with zero extra LLM calls after verify`() = runTest {
        var openUrlExecutions = 0
        val launcher = UrlLauncher { url ->
            openUrlExecutions++
            url == "https://file.io"
        }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = launcher)
        val logger = SafeLogger { _, _, _ -> }
        val sink = AgentNotificationSink { _, _, _ -> }

        val llm = ScriptedLlm { idx, req ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Open file.io","steps":[{"title":"Open file.io","description":"Launch file.io"},{"title":"Finish","description":"Complete task"}]}""",
                    toolCalls = emptyList(),
                    promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "stop"
                )
                1 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(parseCall("tc1", "open_url", """{"url":"https://file.io"}""")),
                    promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "tool_calls"
                )
                2 -> {
                    // Model prompt MUST already include step 1 marked COMPLETED before second execute turn
                    val planStatusMsg = req.messages.lastOrNull { it.content?.contains(PromptSecurity.PLAN_STATUS_MARKER) == true }?.content.orEmpty()
                    assertTrue("Step 0 must be marked COMPLETED before next LLM call: $planStatusMsg", planStatusMsg.contains("COMPLETED"))
                    // Model tries calling identical open_url again + then calls finish_task
                    ChatCompletionResult(
                        assistantContent = "",
                        toolCalls = listOf(
                            parseCall("tc2", "open_url", """{ "url" : "https://file.io" }"""),
                            parseCall("tc3", "finish_task", """{"summary":"Launched file.io","verification_notes":"Single Intent sent"}""")
                        ),
                        promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "tool_calls"
                    )
                }
                3 -> ChatCompletionResult(
                    assistantContent = """{"verified":true,"verification_notes":"Confirmed single launch."}""",
                    toolCalls = emptyList(),
                    promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "stop"
                )
                else -> error("Extra LLM call #$idx must never happen after verified completion!")
            }
        }

        val engine = AgentEngine(llm, tools, taskRepo, sink, logger)
        val taskId = taskRepo.createTask("Open file.io", "meta/llama-3.1-70b-instruct", 20, 20_000, 60_000L)
        engine.runTask(taskId, InMemorySettingsStore().settings.value)

        // Exact single launch! Second identical open_url was blocked by canonical duplicate guard
        assertEquals(1, openUrlExecutions)
        // Exact 4 LLM calls: PLAN(0) + EXECUTE1(1) + EXECUTE2(2) + VERIFY(3) — zero extra calls!
        assertEquals(4, llm.callCount)
        assertEquals(TaskStatus.COMPLETED, taskRepo.getTask(taskId)!!.status)
        val events = taskRepo.getEvents(taskId)
        assertTrue(events.any { it.eventType == "DUPLICATE_GUARD" && it.title.contains("open_url") })
    }

    @Test
    fun `A1 two consecutive no-progress turns and maxIterations pause task safely`() = runTest {
        val sink = AgentNotificationSink { _, _, _ -> }
        val logger = SafeLogger { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { false })

        // Test 1: 2 consecutive turns with no tool calls pause the task
        val stalledLlm = ScriptedLlm { idx, _ ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Plan","steps":[{"title":"Step","description":"Work"}]}""",
                    toolCalls = emptyList(), promptTokens = 10, completionTokens = 10, totalTokens = 20, finishReason = "stop"
                )
                else -> ChatCompletionResult(
                    assistantContent = "Thinking without calling tools",
                    toolCalls = emptyList(), promptTokens = 10, completionTokens = 10, totalTokens = 20, finishReason = "stop"
                )
            }
        }
        val engine1 = AgentEngine(stalledLlm, tools, taskRepo, sink, logger)
        val tid1 = taskRepo.createTask("No progress task", "m", 20, 20_000, 60_000L)
        engine1.runTask(tid1, InMemorySettingsStore().settings.value)
        assertEquals(TaskStatus.PAUSED, taskRepo.getTask(tid1)!!.status)
        assertEquals(3, stalledLlm.callCount) // 1 plan + 2 no-progress execute turns

        // Test 2: maxIterationsPerTask caps loop iterations cleanly
        var stepCounter = 0
        val loopingLlm = ScriptedLlm { idx, _ ->
            if (idx == 0) {
                ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Plan","steps":[{"title":"Step","description":"Work"}]}""",
                    toolCalls = emptyList(), promptTokens = 10, completionTokens = 10, totalTokens = 20, finishReason = "stop"
                )
            } else {
                stepCounter++
                ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(parseCall("o$stepCounter", "open_url", """{"url":"https://step-$stepCounter.example"}""")),
                    promptTokens = 10, completionTokens = 10, totalTokens = 20, finishReason = "tool_calls"
                )
            }
        }
        val fastTools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })
        val engine2 = AgentEngine(loopingLlm, fastTools, taskRepo, sink, logger)
        val tid2 = taskRepo.createTask("Max iterations", "m", 50, 50_000, 120_000L, maxIterations = 2)
        engine2.runTask(tid2, InMemorySettingsStore(ProviderSettings(apiKey = "k", selectedModel = "m", maxIterationsPerTask = 2, askBeforeRunningPlans = false)).settings.value)
        val paused2 = taskRepo.getTask(tid2)!!
        assertEquals(TaskStatus.PAUSED, paused2.status)
        val events2 = taskRepo.getEvents(tid2).joinToString(" | ") { "${it.eventType}:${it.title}(${it.detail})" }
        assertTrue(
            "Expected maximum iterations pause, got errorMessage='${paused2.errorMessage}', events=[$events2]",
            paused2.errorMessage.orEmpty().contains("maximum iterations", ignoreCase = true)
        )
        assertEquals(3, loopingLlm.callCount) // 1 plan + 2 iterations
    }

    @Test
    fun `A1 plan preview pauses before execution and runs edited steps once approved`() = runTest {
        val logger = SafeLogger { _, _, _ -> }
        val sink = AgentNotificationSink { _, _, _ -> }
        val tools = ToolRegistry.createStage1Registry(urlLauncher = UrlLauncher { true })

        val llm = ScriptedLlm { idx, _ ->
            when (idx) {
                0 -> ChatCompletionResult(
                    assistantContent = """{"plan_summary":"Draft plan","steps":[{"title":"Original step","description":"Old desc"}]}""",
                    toolCalls = emptyList(), promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "stop"
                )
                1 -> ChatCompletionResult(
                    assistantContent = "",
                    toolCalls = listOf(parseCall("f1", "finish_task", """{"summary":"Executed edited plan","verification_notes":"OK"}""")),
                    promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "tool_calls"
                )
                else -> ChatCompletionResult(
                    assistantContent = """{"verified":true,"verification_notes":"Verified edited plan."}""",
                    toolCalls = emptyList(), promptTokens = 20, completionTokens = 20, totalTokens = 40, finishReason = "stop"
                )
            }
        }

        val engine = AgentEngine(llm, tools, taskRepo, sink, logger)
        val settingsStore = InMemorySettingsStore(
            ProviderSettings(apiKey = "nvapi-k", selectedModel = "m", askBeforeRunningPlans = true)
        )
        var startCount = 0
        val coordinator = TaskCoordinator(
            taskRepository = taskRepo,
            agentEngine = engine,
            settingsStore = settingsStore,
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) { startCount++ }
                override fun requestStopIfNoActiveTasks() {}
            },
            logger = logger
        )

        val tid = taskRepo.createTask("Preview plan task", "m", 10, 10_000, 60_000L)
        engine.runTask(tid, settingsStore.settings.value)

        // Task pauses in WAITING_FOR_USER with planApprovalPending=true after 1 PLAN call
        val awaiting = taskRepo.getTask(tid)!!
        assertEquals(TaskStatus.WAITING_FOR_USER, awaiting.status)
        assertTrue(awaiting.planApprovalPending)
        assertEquals(1, llm.callCount)

        // User edits steps and approves plan
        val approved = coordinator.approvePlan(
            taskId = tid,
            editedSteps = listOf("Edited step A" to "Do A safely", "Edited step B" to "Finish")
        )
        assertTrue(approved)
        assertEquals(1, startCount)
        val afterApprove = taskRepo.getTask(tid)!!
        assertEquals(TaskStatus.RUNNING, afterApprove.status)
        assertFalse(afterApprove.planApprovalPending)
        assertEquals(2, afterApprove.totalSteps)

        // Engine resumes and runs edited plan without replanning
        engine.runTask(tid, settingsStore.settings.value)
        assertEquals(TaskStatus.COMPLETED, taskRepo.getTask(tid)!!.status)
        assertEquals(3, llm.callCount)
        assertTrue(llm.requests[1].messages.any { it.content?.contains("Edited step A") == true })
    }

    @Test
    fun `A1 open_url honors BrowserLinkPreference with single Intent and honest VERIFIED vs LAUNCHED vs FAILED`() = runTest {
        val launchedIntents = mutableListOf<Intent>()
        val stubBrowser = StubBrowserController(openSuccess = true)

        // 1. IN_APP_WEBVIEW -> VERIFIED via BrowserController, 0 external Intents
        var currentPref = BrowserLinkPreference.IN_APP_WEBVIEW
        var installedPackages = setOf<String>()
        val launcher = AndroidUrlLauncher(
            context = context,
            preferenceProvider = { currentPref },
            browserControllerProvider = { stubBrowser },
            packageInstallerCheck = { pkg -> installedPackages.contains(pkg) },
            singleIntentLauncher = { intent -> launchedIntents.add(intent); true }
        )
        val openUrlTool = OpenUrlTool(launcher)
        val ctx = ToolExecutionContext(
            taskId = 1L, stepIndex = 0, phase = StepPhase.EXECUTE, conversationJson = "[]",
            usedRequests = 0, usedTokens = 0, elapsedDurationMs = 0L,
            taskRepository = taskRepo, notificationSink = AgentNotificationSink { _, _, _ -> },
            approvedActions = emptySet(), isCancelledOrPaused = { false }
        )

        val inAppRes = openUrlTool.execute(buildJsonObject { put("url", "https://example.com") }, ctx)
        assertTrue(inAppRes.success)
        assertEquals("VERIFIED", inAppRes.outcomeState)
        assertEquals(1, stubBrowser.openCalls)
        assertEquals(0, launchedIntents.size)

        // 2. QUETTA when NOT installed -> FAILED, ZERO silent fallback to Chrome!
        currentPref = BrowserLinkPreference.QUETTA
        installedPackages = setOf(BrowserLinkPreference.CHROME.packageName!!)
        val quettaMissing = openUrlTool.execute(buildJsonObject { put("url", "https://file.io") }, ctx)
        assertFalse(quettaMissing.success)
        assertEquals("FAILED", quettaMissing.outcomeState)
        assertTrue(quettaMissing.output.contains("not installed", ignoreCase = true))
        assertEquals(0, launchedIntents.size)

        // 3. QUETTA installed -> LAUNCHED (single explicit-package Intent, honest LAUNCHED status)
        installedPackages = setOf(BrowserLinkPreference.QUETTA.packageName!!)
        val quettaOk = openUrlTool.execute(buildJsonObject { put("url", "https://file.io") }, ctx)
        assertTrue(quettaOk.success)
        assertEquals("LAUNCHED", quettaOk.outcomeState)
        assertEquals(1, launchedIntents.size)
        assertEquals(BrowserLinkPreference.QUETTA.packageName, launchedIntents[0].`package`)

        // 4. ASK_EACH_TIME -> requires confirmation until approved
        currentPref = BrowserLinkPreference.ASK_EACH_TIME
        val askRes = openUrlTool.execute(buildJsonObject { put("url", "https://ask.example") }, ctx)
        assertFalse(askRes.success)
        assertTrue(askRes.requiresUserAction)
        assertEquals("open_url_choice:https://ask.example", askRes.confirmationActionKey)

        val approvedCtx = ctx.copy(approvedActions = setOf("open_url_choice:https://ask.example"))
        val approvedRes = openUrlTool.execute(buildJsonObject { put("url", "https://ask.example") }, approvedCtx)
        assertTrue(approvedRes.success)
        assertEquals("VERIFIED", approvedRes.outcomeState)
    }

    @Test
    fun `A2 voice dedupe persists across recreated controllers, drops non-active tasks, and uses QUEUE_FLUSH on completion`() = runTest {
        val clock = AtomicLong(1_000_000L)
        val spoken = mutableListOf<Triple<String, Int, Float>>()

        val voice1 = AndroidVoiceOutputController(
            context = context,
            logger = SafeLogger { _, _, _ -> },
            spokenEventDao = db.spokenEventDao(),
            isAppInForeground = { true },
            nowMs = { clock.get() },
            enableEngine = false,
            testSpeakSink = { text, mode, rate -> spoken.add(Triple(text, mode, rate)) }
        )
        val voiceSettings = ProviderSettings(
            voiceEnabled = true,
            voiceProgressEnabled = true,
            voiceFinalReportOnly = false,
            voiceSpeechRate = 1.25f,
            voiceSpeakInBackground = false
        )

        // Without active task -> silent!
        voice1.setHasActiveTask(false)
        voice1.narrateVerifiedStep("Should not speak", true, voiceSettings, eventId = "evt_inactive")
        voice1.processForTesting()
        assertEquals(0, spoken.size)

        // With active task -> speaks step & persists eventId
        voice1.setHasActiveTask(true)
        voice1.narrateVerifiedStep("Open dashboard", true, voiceSettings, eventId = "step_1_1")
        // Same text within 10s (even with different eventId) is deduped
        voice1.narrateVerifiedStep("Open dashboard", true, voiceSettings, eventId = "step_1_dup")
        voice1.processForTesting()
        assertEquals(1, spoken.size)
        assertEquals(1.25f, spoken[0].third, 0.01f)
        voice1.shutdown()

        // Recreated controller reading same SpokenEventDao skips "step_1_1" even past 10s!
        clock.addAndGet(30_000L)
        val voice2 = AndroidVoiceOutputController(
            context = context,
            logger = SafeLogger { _, _, _ -> },
            spokenEventDao = db.spokenEventDao(),
            isAppInForeground = { true },
            nowMs = { clock.get() },
            enableEngine = false,
            testSpeakSink = { text, mode, rate -> spoken.add(Triple(text, mode, rate)) }
        )
        voice2.setHasActiveTask(true)
        voice2.narrateVerifiedStep("Open dashboard", true, voiceSettings, eventId = "step_1_1")
        voice2.narrateTaskCompletion("All done cleanly", true, voiceSettings, eventId = "complete_1")
        voice2.processForTesting()

        assertEquals(2, spoken.size)
        assertEquals("Task completed and verified. All done cleanly", spoken[1].first)
        assertEquals(android.speech.tts.TextToSpeech.QUEUE_FLUSH, spoken[1].second)
        voice2.shutdown()
    }

    @Test
    fun `lifecycle crash recovery, secret-free settings export-import, RiskPolicy, and accessibility allowlist hold under hardening`() = runTest {
        // 1. recoverInterruptedTasksOnLaunch moves RUNNING / PLANNING -> PAUSED
        val tRunning = taskRepo.createTask("Interrupted running", "m", 10, 10_000, 60_000L)
        taskRepo.updateStatus(tRunning, TaskStatus.RUNNING)
        val logger = SafeLogger { _, _, _ -> }.apply {
            registerSecret("nvapi-super-secret-000111222")
        }
        val coordinator = TaskCoordinator(
            taskRepository = taskRepo,
            agentEngine = AgentEngine(
                ScriptedLlm { _, _ -> ChatCompletionResult("", emptyList(), 0, 0, 0, "stop") },
                ToolRegistry.createStage1Registry(UrlLauncher { true }),
                taskRepo,
                AgentNotificationSink { _, _, _ -> },
                logger
            ),
            settingsStore = InMemorySettingsStore(),
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            logger = logger
        )
        coordinator.recoverInterruptedTasksOnLaunch()
        assertEquals(TaskStatus.PAUSED, taskRepo.getTask(tRunning)!!.status)

        // 2. Settings export NEVER includes API key, and import restores non-secret fields
        val store1 = EncryptedSettingsStore(context, logger)
        store1.updateApiKey("nvapi-super-secret-000111222")
        store1.updateAgentSafetySettings(
            maxIterationsPerTask = 42,
            openLinksIn = BrowserLinkPreference.CHROME,
            askBeforeRunningPlans = false,
            companionAllowWebViewFallback = true
        )
        store1.updateAccessibilityAllowlist(setOf("com.example.allowed"))
        val exported = store1.exportSettingsJsonWithoutSecrets()
        assertFalse("Export must never contain API key!", exported.contains("nvapi-"))
        assertTrue(exported.contains("CHROME"))

        val store2 = EncryptedSettingsStore(context, logger)
        store2.clearApiKey()
        val importRes = store2.importSettingsJson(exported)
        assertTrue(importRes.isSuccess)
        assertEquals(42, store2.settings.value.maxIterationsPerTask)
        assertEquals(BrowserLinkPreference.CHROME, store2.settings.value.openLinksIn)
        assertFalse(store2.settings.value.askBeforeRunningPlans)
        assertTrue(store2.settings.value.companionAllowWebViewFallback)
        assertEquals(setOf("com.example.allowed"), store2.settings.value.accessibilityAllowlistPackages)
        assertEquals("", store2.settings.value.apiKey)

        // 3. RiskPolicy enforces confirmation on destructive web options
        val selectTool = SelectWebOptionTool(StubBrowserController())
        val ctx = ToolExecutionContext(
            taskId = 1L, stepIndex = 0, phase = StepPhase.EXECUTE, conversationJson = "[]",
            usedRequests = 0, usedTokens = 0, elapsedDurationMs = 0L,
            taskRepository = taskRepo, notificationSink = AgentNotificationSink { _, _, _ -> },
            approvedActions = emptySet(), isCancelledOrPaused = { false }
        )
        val blockedSelect = selectTool.execute(
            buildJsonObject {
                put("option", "Delete account permanently")
                put("selector", "#danger-action")
            },
            ctx
        )
        assertFalse(blockedSelect.success)
        assertTrue(blockedSelect.requiresUserAction)
        assertTrue(blockedSelect.output.contains("BLOCKED_BY_RISK_POLICY"))

        // 4. CrashHandler redacts secret from crash stack/message and consumes flag cleanly
        val report = CrashHandler.buildRedactedCrashReport(
            safeLogger = logger,
            thread = Thread.currentThread(),
            throwable = RuntimeException("Auth header leaked nvapi-super-secret-000111222")
        )
        assertFalse(report.contains("nvapi-super-secret-000111222"))
        assertTrue(report.contains("[REDACTED"))
        File(context.filesDir, "crash_recovery_pending.flag").writeText("12345")
        assertTrue(CrashHandler.consumeCrashFlag(context))
        assertFalse(CrashHandler.consumeCrashFlag(context))

        // 5. Accessibility controller cleanly handles disabled state and allowlist config
        val acc = AndroidAccessibilityController(context) { setOf("com.allowed.app") }
        val disabledInspect = acc.inspectCurrentScreen()
        assertFalse(disabledInspect.success)
    }
}
