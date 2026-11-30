package com.example.data

import kotlinx.coroutines.flow.Flow

class SessionRepository(
    private val sessionDao: BrowserSessionDao
) {
    val allSessions: Flow<List<BrowserSession>> = sessionDao.observeAllSessions()
    val activeSessions: Flow<List<BrowserSession>> = sessionDao.observeActiveSessions()

    fun observeSession(sessionId: Long): Flow<BrowserSession?> = sessionDao.observeSession(sessionId)

    suspend fun getSession(sessionId: Long): BrowserSession? = sessionDao.getSessionById(sessionId)

    suspend fun getActiveSessions(): List<BrowserSession> = sessionDao.getActiveSessions()

    suspend fun createSession(
        name: String,
        url: String,
        monitoringIntervalMs: Long = 30_000L,
        maxReconnectAttempts: Int = 5,
        retryDelayMs: Long = 2_000L,
        maxDurationMs: Long = 1_800_000L,
        notifyOnDisconnect: Boolean = true,
        autoReconnect: Boolean = true,
        preservePage: Boolean = true
    ): Long {
        val now = System.currentTimeMillis()
        return sessionDao.insertSession(
            BrowserSession(
                name = name.trim(),
                url = url.trim(),
                monitoringIntervalMs = monitoringIntervalMs.coerceIn(5_000L, 600_000L),
                maxReconnectAttempts = maxReconnectAttempts.coerceIn(0, 25),
                retryDelayMs = retryDelayMs.coerceIn(500L, 120_000L),
                maxDurationMs = maxDurationMs.coerceIn(30_000L, 86_400_000L),
                notifyOnDisconnect = notifyOnDisconnect,
                autoReconnect = autoReconnect,
                preservePage = preservePage,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun updateSession(session: BrowserSession) {
        sessionDao.updateSession(session.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteSession(sessionId: Long) {
        sessionDao.deleteSessionById(sessionId)
    }
}
