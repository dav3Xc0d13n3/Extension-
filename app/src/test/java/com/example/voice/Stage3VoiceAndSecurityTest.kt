package com.example.voice

import android.content.Context
import android.speech.SpeechRecognizer
import android.view.ViewGroup
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GlobalRateLimitCoordinator
import com.example.ai.LlmException
import com.example.browser.BrowserActionResult
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.browser.UnsavedWorkReport
import com.example.data.NemoDatabase
import com.example.data.SessionHealthState
import com.example.data.SessionRepository
import com.example.data.SessionStatus
import com.example.recovery.RecoveryEngine
import com.example.service.AgentNotificationSink
import com.example.settings.LogSink
import com.example.settings.ProviderSettings
import com.example.settings.SafeLogger
import com.example.settings.VoiceNarrationMode
import com.example.tasks.AgentServiceController
import com.example.tasks.HttpReachabilityChecker
import com.example.tasks.HttpReachabilityResult
import com.example.tasks.SessionMonitorManager
import com.example.tasks.SessionRetryPolicy
import com.example.tasks.SessionWorkScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage3VoiceAndSecurityTest {

    private lateinit var context: Context
    private lateinit var db: NemoDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `SafeLogger redacts API keys AND cookies from all logs and diagnostics exports`() {
        val written = mutableListOf<String>()
        val logger = SafeLogger(LogSink { _, _, msg -> written.add(msg) })
        logger.registerSecret("nvapi-live-supersecret-987654")

        logger.i("AuthTest", "Authorization: Bearer tok_secret_abc123")
        logger.w("CookieTest", "Cookie: session_id=xyz999secret; sid=s123456; JSESSIONID=ABCDE999; csrftoken=csrf_999")
        logger.e("HeaderTest", "Set-Cookie: auth_token=my_cookie_value; HttpOnly; Secure", Exception("nvapi-live-supersecret-987654 failed"))

        val exported = logger.exportRedactedLogs(
            headerLines = listOf("Header key nvapi-live-supersecret-987654", "Cookie: sid=leak")
        )

        assertFalse(exported.contains("987654"))
        assertFalse(exported.contains("tok_secret_abc123"))
        assertFalse(exported.contains("xyz999secret"))
        assertFalse(exported.contains("s123456"))
        assertFalse(exported.contains("ABCDE999"))
        assertFalse(exported.contains("csrf_999"))
        assertFalse(exported.contains("my_cookie_value"))
        assertTrue(exported.contains("[REDACTED]"))
        assertTrue(exported.contains("[REDACTED_COOKIE]"))
        assertTrue(written.none { it.contains("xyz999secret") || it.contains("987654") })
    }

    @Test
    fun `VoiceNarrationGate never narrates when idle and never claims unverified success`() {
        val enabledSettings = ProviderSettings(
            voiceEnabled = true,
            voiceNarrationMode = VoiceNarrationMode.PROGRESS_AND_COMPLETION
        )

        // Idle (hasActiveTask = false) -> MUST return null
        assertNull(
            VoiceNarrationGate.buildProgressUtterance(
                hasActiveTask = false,
                stepVerified = true,
                stepTitle = "Opened dashboard",
                settings = enabledSettings
            )
        )

        // Unverified step -> MUST return null
        assertNull(
            VoiceNarrationGate.buildProgressUtterance(
                hasActiveTask = true,
                stepVerified = false,
                stepTitle = "Clicked button",
                settings = enabledSettings
            )
        )

        // Unverified completion -> MUST return null
        assertNull(
            VoiceNarrationGate.buildCompletionUtterance(
                taskVerified = false,
                summary = "Done",
                settings = enabledSettings
            )
        )

        // Active + verified -> narrates accurately
        val progress = VoiceNarrationGate.buildProgressUtterance(
            hasActiveTask = true,
            stepVerified = true,
            stepTitle = "Saved checkpoint",
            settings = enabledSettings
        )
        assertEquals("Step verified: Saved checkpoint", progress)

        // Completion-only mode suppresses progress but allows verified completion
        val completionOnly = enabledSettings.copy(voiceNarrationMode = VoiceNarrationMode.COMPLETION_ONLY)
        assertNull(VoiceNarrationGate.buildProgressUtterance(true, true, "Step 1", completionOnly))
        assertTrue(
            VoiceNarrationGate.buildCompletionUtterance(true, "Checked inbox", completionOnly)!!
                .contains("Task completed and verified")
        )

        // Disabled -> always null
        val muted = enabledSettings.copy(voiceEnabled = false)
        assertNull(VoiceNarrationGate.buildProgressUtterance(true, true, "Step 1", muted))
        assertNull(VoiceNarrationGate.buildCompletionUtterance(true, "Summary", muted))
    }

    @Test
    fun `AndroidSpeechInputController maps missing permission and recognizer errors cleanly`() {
        val controller = AndroidSpeechInputController(context, SafeLogger { _, _, _ -> })

        // Missing permission by default in Robolectric -> updates state cleanly without crashing
        var callbackCalled = false
        controller.startListening { callbackCalled = true }
        assertFalse(callbackCalled)
        assertEquals(VoiceInputErrorType.PERMISSION_DENIED, controller.state.value.errorType)
        assertTrue(controller.state.value.errorMessage.orEmpty().contains("permission", ignoreCase = true))

        assertEquals(
            VoiceInputErrorType.NO_SPEECH,
            AndroidSpeechInputController.mapSpeechError(SpeechRecognizer.ERROR_NO_MATCH).first
        )
        assertEquals(
            VoiceInputErrorType.AUDIO_ERROR,
            AndroidSpeechInputController.mapSpeechError(SpeechRecognizer.ERROR_AUDIO).first
        )
        controller.destroy()
    }

    @Test
    fun `local session monitoring remains usable when AI API is unavailable`() = runTest {
        val rateLimitCoordinator = GlobalRateLimitCoordinator()
        rateLimitCoordinator.recordUnavailable(
            LlmException.ApiError(503, "AI endpoint unreachable").message ?: "503"
        )
        assertTrue(rateLimitCoordinator.apiHealthState.value.isOfflineOrDown)

        val sessionRepo = SessionRepository(db.browserSessionDao())
        val fakeBrowser = object : BrowserController {
            override val liveState: StateFlow<BrowserLiveState> = MutableStateFlow(
                BrowserLiveState(currentUrl = "https://local.monitor", isTabOpen = true, pageLoaded = true)
            )
            override suspend fun openUrl(url: String) = BrowserActionResult(true, observed = "ok")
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
            override fun attachToContainer(container: ViewGroup) {}
            override fun detachFromContainer(container: ViewGroup) {}
        }

        val monitor = SessionMonitorManager(
            context = context,
            sessionRepository = sessionRepo,
            browserController = fakeBrowser,
            notificationSink = AgentNotificationSink { _, _, _ -> },
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            workScheduler = SessionWorkScheduler {},
            logger = SafeLogger { _, _, _ -> },
            httpChecker = HttpReachabilityChecker { HttpReachabilityResult(reachable = true, statusCode = 200) },
            retryPolicy = SessionRetryPolicy(),
            networkAvailabilityOverride = { true },
            recoveryEngine = RecoveryEngine()
        )

        val sid = sessionRepo.createSession("Offline AI Resilient Monitor", "https://local.monitor")
        monitor.startSession(sid)
        val evaluated = monitor.evaluateSessionHealthOnce(sid)!!
        assertEquals(SessionHealthState.HEALTHY, evaluated.healthState)
        assertEquals(SessionStatus.MONITORING, evaluated.status)
        monitor.cleanup()
    }
}
