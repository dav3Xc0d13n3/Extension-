package com.example.recovery

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.NemoDatabase
import com.example.data.RecoveryRepository
import com.example.settings.SafeLogger
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage3RecoveryEngineTest {

    private lateinit var db: NemoDatabase
    private lateinit var recoveryRepo: RecoveryRepository
    private lateinit var engine: RecoveryEngine

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        recoveryRepo = RecoveryRepository(db.recoveryEventDao())
        engine = RecoveryEngine(recoveryRepository = recoveryRepo, logger = SafeLogger { _, _, _ -> })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `classifies all ten Stage 3 failure types accurately`() {
        assertEquals(
            FailureType.NETWORK,
            engine.classifyFailure(FailureSignal.ApiFailure(1L, "EXECUTE", UnknownHostException("offline")))
        )
        assertEquals(
            FailureType.API_ERROR,
            engine.classifyFailure(FailureSignal.ApiFailure(1L, "EXECUTE", IllegalStateException("500"), statusCode = 500))
        )
        assertEquals(
            FailureType.RATE_LIMIT,
            engine.classifyFailure(FailureSignal.ApiFailure(1L, "EXECUTE", IllegalStateException("429"), statusCode = 429, isRateLimit = true))
        )
        assertEquals(
            FailureType.PERMISSION_MISSING,
            engine.classifyFailure(FailureSignal.ToolFailure(1L, "click_element", "{}", "Accessibility disabled", isPermissionMissing = true))
        )
        assertEquals(
            FailureType.ELEMENT_NOT_FOUND,
            engine.classifyFailure(FailureSignal.ToolFailure(1L, "click_element", "{\"target\":\"Pay\"}", "No matching node", isNotFound = true))
        )
        assertEquals(
            FailureType.UNEXPECTED_NAVIGATION,
            engine.classifyFailure(FailureSignal.MonitorFailure(2L, "Portal", "LOGIN_REQUIRED", "Login required", isLoginRequired = true))
        )
        assertEquals(
            FailureType.BROWSER_CRASH,
            engine.classifyFailure(FailureSignal.ToolFailure(1L, "inspect_webpage", "{}", "Render process gone", isBrowserCrash = true))
        )
        assertEquals(
            FailureType.INVALID_TOOL_CALL,
            engine.classifyFailure(FailureSignal.ToolFailure(1L, "bad_tool", "{bad", "Parse error", isParseOrValidationError = true))
        )
        assertEquals(
            FailureType.STUCK_TASK,
            engine.classifyFailure(FailureSignal.StuckTaskFailure(1L, idleMs = 95_000L, phase = "EXECUTE"))
        )
        assertEquals(
            FailureType.PROCESS_RECREATION,
            engine.classifyFailure(FailureSignal.ProcessRecreationSignal(taskId = 1L, sourceLabel = "AppLaunch", detail = "Restored"))
        )
    }

    @Test
    fun `strategy escalates cleanly and enforces strict 3-strike rule on same action`() = runTest {
        val failingSignal = FailureSignal.ToolFailure(
            taskId = 10L,
            toolName = "click_element",
            rawArgs = "{\"target\":\"Submit\"}",
            output = "Element not found",
            isNotFound = true
        )

        // 1st failure -> REINSPECT
        val d1 = engine.evaluateAndRecord(failingSignal, replanCount = 0, maxReplans = 2, canReloadSafely = true)
        assertEquals(RecoveryStrategy.REINSPECT, d1.strategy)
        assertEquals(1, d1.actionFailureCount)
        assertFalse(d1.shouldPause)

        // 2nd failure -> RELOAD_IF_SAFE
        val d2 = engine.evaluateAndRecord(failingSignal, replanCount = 0, maxReplans = 2, canReloadSafely = true)
        assertEquals(RecoveryStrategy.RELOAD_IF_SAFE, d2.strategy)
        assertEquals(2, d2.actionFailureCount)

        // 3rd failure on SAME action -> MUST NOT repeat RETRY; escalates to REPLAN
        val d3 = engine.evaluateAndRecord(failingSignal, replanCount = 0, maxReplans = 2, canReloadSafely = true)
        assertEquals(RecoveryStrategy.REPLAN, d3.strategy)
        assertEquals(3, d3.actionFailureCount)

        // 4th failure on SAME action -> pauses safely so it can never loop forever
        val d4 = engine.evaluateAndRecord(failingSignal, replanCount = 1, maxReplans = 2, canReloadSafely = true)
        assertEquals(RecoveryStrategy.PAUSE_SAFELY, d4.strategy)
        assertTrue(d4.shouldPause)
        assertTrue(d4.requiresUserAttention)

        val stored = recoveryRepo.getEventsForTask(10L)
        assertEquals(4, stored.size)
        assertTrue(stored.any { it.strategyUsed == RecoveryStrategy.REPLAN })
        assertTrue(stored.any { it.strategyUsed == RecoveryStrategy.PAUSE_SAFELY })
    }

    @Test
    fun `replan cap prevents further replans and pauses to ask user`() = runTest {
        val repeatedInvalidCall = FailureSignal.ToolFailure(
            taskId = 20L,
            toolName = "fill_web_input",
            rawArgs = "{\"selector\":\"#missing\"}",
            output = "Validation error",
            isParseOrValidationError = true
        )

        // Attempt 1 -> RETRY, Attempt 2 & 3 with replanCount already at cap (2/2) -> asks user / pauses
        engine.evaluateAndRecord(repeatedInvalidCall, replanCount = 2, maxReplans = 2)
        val atSecondFailure = engine.evaluateAndRecord(repeatedInvalidCall, replanCount = 2, maxReplans = 2)
        assertEquals(RecoveryStrategy.ASK_USER, atSecondFailure.strategy)
        assertTrue(atSecondFailure.shouldPause)
        assertTrue(atSecondFailure.requiresUserAttention)

        // Also at 3rd failure when replanCount == maxReplans -> ASK_USER, NOT REPLAN
        val anotherAction = FailureSignal.ToolFailure(20L, "scroll_screen", "{}", "Missing", isNotFound = true)
        engine.evaluateAndRecord(anotherAction, replanCount = 2, maxReplans = 2)
        engine.evaluateAndRecord(anotherAction, replanCount = 2, maxReplans = 2)
        val thirdAtCap = engine.evaluateAndRecord(anotherAction, replanCount = 2, maxReplans = 2)
        assertFalse(thirdAtCap.strategy == RecoveryStrategy.REPLAN)
        assertTrue(thirdAtCap.shouldPause)
        assertTrue(thirdAtCap.requiresUserAttention)
    }

    @Test
    fun `stuck task watchdog triggers via local timer without any AI calls`() = runBlocking {
        var fakeNow = 1_000L
        var triggeredIdleMs = 0L
        var triggeredCount = 0

        val watchdog = StuckTaskWatchdog(
            nowMs = { fakeNow }
        )

        watchdog.startWatching(
            taskId = 99L,
            timeoutMs = 80L,
            checkIntervalMs = 20L
        ) { _, idleMs ->
            triggeredCount++
            triggeredIdleMs = idleMs
        }

        // Advance simulated clock past timeout without pinging heartbeat
        delay(30L)
        fakeNow = 1_200L
        delay(60L)
        watchdog.stopAll()

        assertEquals(1, triggeredCount)
        assertTrue(triggeredIdleMs >= 80L)
    }

    @Test
    fun `same action failure counter never repeats RETRY infinitely for API or network errors`() = runTest {
        val netSig = FailureSignal.ApiFailure(
            taskId = 55L,
            phase = "EXECUTE",
            throwable = SocketTimeoutException("timeout"),
            isNetworkOrTimeout = true
        )
        val d1 = engine.evaluateAndRecord(netSig, hasCheckpoint = true)
        val d2 = engine.evaluateAndRecord(netSig, hasCheckpoint = true)
        val d3 = engine.evaluateAndRecord(netSig, hasCheckpoint = true)

        assertEquals(RecoveryStrategy.WAIT, d1.strategy)
        assertEquals(RecoveryStrategy.RESTORE_CHECKPOINT, d2.strategy)
        assertTrue(d2.shouldPause)
        assertTrue(d3.strategy == RecoveryStrategy.REPLAN || d3.strategy == RecoveryStrategy.ASK_USER || d3.strategy == RecoveryStrategy.PAUSE_SAFELY)
    }
}
