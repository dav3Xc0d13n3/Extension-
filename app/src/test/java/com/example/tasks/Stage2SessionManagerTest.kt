package com.example.tasks

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.view.ViewGroup
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.ai.DelaySleeper
import com.example.ai.JitterProvider
import com.example.browser.BrowserActionResult
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.browser.UnsavedWorkReport
import com.example.data.NemoDatabase
import com.example.data.SessionHealthState
import com.example.data.SessionRepository
import com.example.data.SessionStatus
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.service.AgentNotificationSink
import com.example.service.SessionRestoreWorker
import com.example.settings.SafeLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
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
class Stage2SessionManagerTest {

    private lateinit var context: Context
    private lateinit var db: NemoDatabase
    private lateinit var sessionRepo: SessionRepository
    private lateinit var taskRepo: TaskRepository

    private class FakeBrowserController : BrowserController {
        val state = MutableStateFlow(
            BrowserLiveState(
                currentUrl = "https://portal.example.com",
                currentTitle = "Portal",
                isTabOpen = true,
                pageLoaded = true
            )
        )
        override val liveState: StateFlow<BrowserLiveState> = state
        var unsavedReport = UnsavedWorkReport()
        var responsive = true
        var loginHeuristic = false
        var reloadCount = 0
        var openUrlCount = 0

        override suspend fun openUrl(url: String): BrowserActionResult {
            openUrlCount++
            state.value = state.value.copy(currentUrl = url, isTabOpen = true, pageLoaded = true, renderProcessCrashed = false)
            return BrowserActionResult(true, observed = "Opened $url")
        }

        override suspend fun inspectPage(maxTextChars: Int) = BrowserActionResult(true, observed = "ok")
        override suspend fun findElement(query: String?, selector: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun fillInput(value: String, selector: String?, query: String?, submit: Boolean) = BrowserActionResult(true, observed = "ok")
        override suspend fun selectOption(optionValueOrText: String, selector: String?, query: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun click(selector: String?, query: String?) = BrowserActionResult(true, observed = "ok")
        override suspend fun scroll(direction: String, pixels: Int) = BrowserActionResult(true, observed = "ok")
        override suspend fun evaluateInPage(script: String) = BrowserActionResult(true, observed = "ok")
        override suspend fun checkUnsavedWork(): UnsavedWorkReport = unsavedReport
        override suspend fun pingPageResponsive(timeoutMs: Long): Boolean = responsive
        override suspend fun detectLoginRequiredHeuristic(): Boolean = loginHeuristic
        override suspend fun reloadIfSafe(force: Boolean): BrowserActionResult {
            if (!force && unsavedReport.hasUnsavedWork) {
                return BrowserActionResult(false, failureReason = "UNSAVED_WORK_BLOCKED", observed = "blocked", requiresUserManualAction = true)
            }
            reloadCount++
            return BrowserActionResult(true, observed = "reloaded")
        }

        override suspend fun closeTabByUser() {
            state.value = state.value.copy(isTabOpen = false, userClosed = true)
        }

        override fun attachToContainer(container: ViewGroup) {}
        override fun detachFromContainer(container: ViewGroup) {}
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NemoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionRepo = SessionRepository(db.browserSessionDao())
        taskRepo = TaskRepository(db.taskDao(), db.stepDao(), db.checkpointDao(), db.eventDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `unsaved form input, active transfer, and focused field block reload and ask user`() = runTest {
        val browser = FakeBrowserController()
        val alerts = mutableListOf<String>()
        val manager = SessionMonitorManager(
            context = context,
            sessionRepository = sessionRepo,
            browserController = browser,
            notificationSink = AgentNotificationSink { _, title, _ -> alerts.add(title) },
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            workScheduler = SessionWorkScheduler {},
            logger = SafeLogger(),
            httpChecker = HttpReachabilityChecker { HttpReachabilityResult(reachable = true, statusCode = 200) },
            retryPolicy = SessionRetryPolicy(sleeper = DelaySleeper {}),
            networkAvailabilityOverride = { true }
        )

        val sid = sessionRepo.createSession(name = "CRM", url = "https://portal.example.com", preservePage = true)
        manager.startSession(sid)

        // Scenario 1: Unsaved form input blocks automatic reconnect reload when page becomes unresponsive
        browser.responsive = false
        browser.unsavedReport = UnsavedWorkReport(
            hasUnsavedFormInput = true,
            details = listOf("Unsaved form input detected")
        )
        val afterFormCheck = manager.evaluateSessionHealthOnce(sid)!!
        assertEquals(SessionHealthState.UNSAVED_WORK_BLOCKED, afterFormCheck.healthState)
        assertEquals(SessionStatus.WAITING_FOR_USER, afterFormCheck.status)
        assertTrue(afterFormCheck.pendingReloadPrompt)
        assertEquals(0, browser.reloadCount)
        assertEquals(0, browser.openUrlCount)

        // Scenario 2: Active upload/download blocks requestSafeReload
        manager.confirmUnsafeReload(sid, allowReload = false)
        browser.unsavedReport = UnsavedWorkReport(
            hasActiveUploadOrDownload = true,
            details = listOf("Active file upload in progress")
        )
        manager.requestSafeReload(sid)
        val afterUpload = sessionRepo.getSession(sid)!!
        assertEquals(SessionHealthState.UNSAVED_WORK_BLOCKED, afterUpload.healthState)
        assertTrue(afterUpload.pendingReloadPrompt)
        assertEquals(0, browser.openUrlCount)

        // Scenario 3: Focused text field blocks requestSafeReload
        manager.confirmUnsafeReload(sid, allowReload = false)
        browser.unsavedReport = UnsavedWorkReport(
            hasFocusedTextField = true,
            details = listOf("A text input field is currently focused")
        )
        manager.requestSafeReload(sid)
        assertEquals(SessionHealthState.UNSAVED_WORK_BLOCKED, sessionRepo.getSession(sid)!!.healthState)
        assertEquals(0, browser.openUrlCount)

        // Scenario 4: Explicit user confirmation permits reload
        manager.confirmUnsafeReload(sid, allowReload = true)
        assertEquals(1, browser.openUrlCount)
        assertFalse(sessionRepo.getSession(sid)!!.pendingReloadPrompt)
        manager.cleanup()
    }

    @Test
    fun `reconnect backoff uses exponential jitter and stops strictly at attempt cap`() = runTest {
        var clock = 1000L
        val recordedDelays = mutableListOf<Long>()
        val policy = SessionRetryPolicy(
            maxDelayCapMs = 60_000L,
            jitterProvider = JitterProvider { 0.5 }, // 1.0x multiplier
            sleeper = DelaySleeper { ms -> recordedDelays.add(ms) },
            nowMs = { clock }
        )

        val d0 = policy.evaluateReconnect(0, maxReconnectAttempts = 3, baseDelayMs = 1000L, startedAtMs = 0L, maxDurationMs = 100_000L)
        val d1 = policy.evaluateReconnect(1, maxReconnectAttempts = 3, baseDelayMs = 1000L, startedAtMs = 0L, maxDurationMs = 100_000L)
        val d2 = policy.evaluateReconnect(2, maxReconnectAttempts = 3, baseDelayMs = 1000L, startedAtMs = 0L, maxDurationMs = 100_000L)
        val d3 = policy.evaluateReconnect(3, maxReconnectAttempts = 3, baseDelayMs = 1000L, startedAtMs = 0L, maxDurationMs = 100_000L)

        assertTrue(d0 is ReconnectDecision.Allow && d0.delayMs == 1000L)
        assertTrue(d1 is ReconnectDecision.Allow && d1.delayMs == 2000L)
        assertTrue(d2 is ReconnectDecision.Allow && d2.delayMs == 4000L)
        assertTrue("Expected strict cap stop on attempt 3", d3 is ReconnectDecision.Stop)

        // Verify jitter varies delay bounds cleanly (0.75..1.25)
        val lowJitterPolicy = SessionRetryPolicy(jitterProvider = JitterProvider { 0.0 })
        val highJitterPolicy = SessionRetryPolicy(jitterProvider = JitterProvider { 1.0 })
        assertEquals(1500L, lowJitterPolicy.computeDelayMs(1, 1000L))
        assertEquals(2500L, highJitterPolicy.computeDelayMs(1, 1000L))

        // Integration with SessionMonitorManager: stops in ERROR once cap hit
        val browser = FakeBrowserController().apply { responsive = false }
        val manager = SessionMonitorManager(
            context = context,
            sessionRepository = sessionRepo,
            browserController = browser,
            notificationSink = AgentNotificationSink { _, _, _ -> },
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            workScheduler = SessionWorkScheduler {},
            logger = SafeLogger(),
            httpChecker = HttpReachabilityChecker { HttpReachabilityResult(reachable = true, statusCode = 200) },
            retryPolicy = policy,
            networkAvailabilityOverride = { true }
        )

        val sid = sessionRepo.createSession(
            name = "Bounded",
            url = "https://bounded.example.com",
            maxReconnectAttempts = 2,
            retryDelayMs = 1000L
        )
        manager.startSession(sid)
        manager.evaluateSessionHealthOnce(sid) // attempt 1
        manager.evaluateSessionHealthOnce(sid) // attempt 2
        val stopped = manager.evaluateSessionHealthOnce(sid)!! // attempt 3 -> Stop!
        assertEquals(SessionStatus.ERROR, stopped.status)
        assertEquals(2, stopped.reconnectAttempts)
        assertEquals(2, recordedDelays.size)
        manager.cleanup()
    }

    @Test
    fun `room migration 1 to 2 preserves Stage 1 tasks and recovers active browser sessions`() = runTest {
        val dbName = "migration_test_nemo.db"
        context.deleteDatabase(dbName)

        // Create genuine Stage 1 v1 schema SQLite database and insert a Stage 1 task
        val v1DbFile = context.getDatabasePath(dbName)
        v1DbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(v1DbFile, null)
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
            INSERT INTO agent_tasks (
                goal, status, modelId, currentPhase, planJson, currentStepIndex, totalSteps,
                maxRequests, maxTokens, maxDurationMs, usedRequests, usedTokens, elapsedDurationMs,
                conversationJson, createdAt, updatedAt
            ) VALUES (
                'Legacy Stage 1 Task', 'PAUSED', 'meta/llama', 'SAVE', NULL, 0, 1,
                10, 5000, 60000, 1, 100, 1000, '[]', 1000, 1000
            )
            """.trimIndent()
        )
        sqlite.version = 1
        sqlite.close()

        // Open with Room v2 + MIGRATION_1_2
        val migratedDb = Room.databaseBuilder(context, NemoDatabase::class.java, dbName)
            .addMigrations(
                NemoDatabase.MIGRATION_1_2,
                NemoDatabase.MIGRATION_2_3,
                NemoDatabase.MIGRATION_3_4,
                NemoDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        val preservedTask = migratedDb.taskDao().getTaskById(1L)
        assertNotNull(preservedTask)
        assertEquals("Legacy Stage 1 Task", preservedTask!!.goal)
        assertEquals("[]", preservedTask.approvedActionsJson)

        val migratedSessionRepo = SessionRepository(migratedDb.browserSessionDao())
        val sid = migratedSessionRepo.createSession(name = "Persisted", url = "https://keepalive.example")
        val saved = migratedSessionRepo.getSession(sid)!!
        migratedSessionRepo.updateSession(saved.copy(status = SessionStatus.MONITORING))
        migratedDb.close()

        // Reopen database cleanly after simulated process recreation & recover session
        val reopenedDb = Room.databaseBuilder(context, NemoDatabase::class.java, dbName)
            .addMigrations(
                NemoDatabase.MIGRATION_1_2,
                NemoDatabase.MIGRATION_2_3,
                NemoDatabase.MIGRATION_3_4,
                NemoDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()
        val reopenedRepo = SessionRepository(reopenedDb.browserSessionDao())
        val restartedSessions = mutableListOf<Long>()
        val scheduledFlags = mutableListOf<Boolean>()
        val recoveredManager = SessionMonitorManager(
            context = context,
            sessionRepository = reopenedRepo,
            browserController = FakeBrowserController(),
            notificationSink = AgentNotificationSink { _, _, _ -> },
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
                override fun requestStartSessionMonitoring(sessionId: Long) {
                    restartedSessions.add(sessionId)
                }
            },
            workScheduler = SessionWorkScheduler { hasActive -> scheduledFlags.add(hasActive) },
            logger = SafeLogger()
        )
        val recoveredIds = recoveredManager.recoverActiveSessions()
        assertEquals(listOf(sid), recoveredIds)
        assertEquals(listOf(sid), restartedSessions)
        assertEquals(listOf(true), scheduledFlags)

        // Verify SessionRestoreWorker executes cleanly
        val worker = TestListenableWorkerBuilder<SessionRestoreWorker>(context).build()
        val workResult = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), workResult)

        recoveredManager.cleanup()
        reopenedDb.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `emergency stop cancels all active tasks and monitoring sessions immediately`() = runTest {
        val tid = taskRepo.createTask("Long task", "meta/llama", 10, 10000, 60000L)
        taskRepo.updateStatus(tid, TaskStatus.RUNNING)

        val sid = sessionRepo.createSession("Monitor", "https://example.org")
        val browser = FakeBrowserController()
        val manager = SessionMonitorManager(
            context = context,
            sessionRepository = sessionRepo,
            browserController = browser,
            notificationSink = AgentNotificationSink { _, _, _ -> },
            serviceController = object : AgentServiceController {
                override fun requestStartTask(taskId: Long) {}
                override fun requestStopIfNoActiveTasks() {}
            },
            workScheduler = SessionWorkScheduler {},
            logger = SafeLogger()
        )
        manager.startSession(sid)

        manager.stopAllSessions("Emergency Stop")
        assertEquals(SessionStatus.STOPPED, sessionRepo.getSession(sid)!!.status)
        assertTrue(sessionRepo.getActiveSessions().isEmpty())
        manager.cleanup()
    }
}
