package com.example.data

import com.example.companion.CompanionScope
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PairedDeviceRepository(
    private val dao: PairedDeviceDao,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    val allDevices: Flow<List<PairedDevice>> = dao.observeAll()

    suspend fun getActiveDevices(): List<PairedDevice> = dao.getActive()

    suspend fun getDevice(deviceId: String): PairedDevice? = dao.getById(deviceId)

    suspend fun upsertDevice(device: PairedDevice) {
        dao.upsert(device)
    }

    suspend fun updateScopes(deviceId: String, scopes: Set<CompanionScope>) {
        val encoded = json.encodeToString(scopes.map { it.wireName }.sorted())
        dao.updateScopes(deviceId, encoded)
    }

    suspend fun updateActivity(deviceId: String, lastSeenAt: Long, lastInboundCounter: Long) {
        dao.updateActivity(deviceId, lastSeenAt, lastInboundCounter)
    }

    suspend fun revokeDevice(deviceId: String) {
        dao.revoke(deviceId)
    }

    suspend fun deleteDevice(deviceId: String) {
        dao.deleteById(deviceId)
    }

    suspend fun clearAll() {
        dao.deleteAll()
    }

    fun parseScopes(scopesJson: String): Set<CompanionScope> {
        val names = runCatching { json.decodeFromString<List<String>>(scopesJson) }.getOrDefault(emptyList())
        return names.mapNotNull { CompanionScope.fromWireName(it) }.toSet()
    }

    fun encodeScopes(scopes: Set<CompanionScope>): String {
        return json.encodeToString(scopes.map { it.wireName }.sorted())
    }
}
