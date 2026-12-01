package com.example.companion

import com.example.settings.SafeLogger
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Minimal, pure-JVM RFC 6455 WebSocket server supporting:
 * - Strict localhost (127.0.0.1) or explicit LAN (0.0.0.0) binding
 * - Strict chrome-extension:// Origin header check on HTTP Upgrade
 * - Bounded frame & message sizes (rejects oversized payloads before buffering)
 * - Per-connection sliding-window rate limiting
 * - Programmatic immediate disconnect / close by deviceId or connectionId
 */
class CompanionWebSocketServer(
    private val logger: SafeLogger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxMessageBytes: Int = CompanionProtocol.MAX_MESSAGE_BYTES,
    private val rateLimitMaxMessages: Int = 40,
    private val rateLimitWindowMs: Long = 10_000L,
    private val heartbeatIntervalMs: Long = 20_000L,
    private val maxMissedPongs: Int = 3,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val listener: Listener
) {
    interface Listener {
        suspend fun onClientConnected(connection: CompanionConnection)
        suspend fun onTextMessage(connection: CompanionConnection, text: String)
        suspend fun onClientDisconnected(connection: CompanionConnection, reason: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val running = AtomicBoolean(false)
    private val connections = ConcurrentHashMap<String, CompanionConnection>()

    val localPort: Int
        get() = serverSocket?.localPort ?: -1

    val isRunning: Boolean
        get() = running.get()

    @Synchronized
    fun start(bindHost: String, port: Int): Int {
        stop()
        val address = InetAddress.getByName(bindHost)
        val socket = ServerSocket(port, 32, address)
        serverSocket = socket
        running.set(true)
        val actualPort = socket.localPort
        logger.i(TAG, "Companion WebSocket server listening on $bindHost:$actualPort")

        acceptJob = scope.launch {
            while (isActive && running.get() && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                scope.launch {
                    handleClientSocket(client)
                }
            }
        }
        return actualPort
    }

    @Synchronized
    fun stop() {
        running.set(false)
        acceptJob?.cancel()
        acceptJob = null
        connections.values.toList().forEach { conn ->
            conn.close(1001, "Server stopped")
        }
        connections.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun activeConnections(): List<CompanionConnection> = connections.values.toList()

    fun disconnectDevice(deviceId: String, reason: String = "Device revoked or disconnected"): Int {
        var count = 0
        connections.values.toList().forEach { conn ->
            if (conn.authenticatedDeviceId == deviceId) {
                conn.close(4001, reason)
                count++
            }
        }
        return count
    }

    private suspend fun handleClientSocket(socket: Socket) {
        socket.tcpNoDelay = true
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val handshake = try {
            readHttpUpgradeRequest(input)
        } catch (e: Exception) {
            writeHttpRejection(output, 400, "Bad Request", e.message ?: "Invalid WebSocket upgrade")
            runCatching { socket.close() }
            return
        }

        if (handshake == null) {
            runCatching { socket.close() }
            return
        }

        val origin = handshake.headers["origin"]
        if (!isAllowedExtensionOrigin(origin)) {
            logger.w(TAG, "Rejected WebSocket connection with invalid Origin: ${origin ?: "(missing)"}")
            writeHttpRejection(output, 403, "Forbidden", "Only chrome-extension:// origins are allowed")
            runCatching { socket.close() }
            return
        }

        val wsKey = handshake.headers["sec-websocket-key"]
        val upgrade = handshake.headers["upgrade"]
        if (wsKey.isNullOrBlank() || !upgrade.equals("websocket", ignoreCase = true)) {
            writeHttpRejection(output, 400, "Bad Request", "Missing WebSocket upgrade headers")
            runCatching { socket.close() }
            return
        }

        val acceptKey = computeWebSocketAccept(wsKey)
        val upgradeResp = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $acceptKey\r\n")
            append("\r\n")
        }
        output.write(upgradeResp.toByteArray(Charsets.US_ASCII))
        output.flush()

        val connection = CompanionConnection(
            connectionId = UUID.randomUUID().toString(),
            origin = normalizeOrigin(origin!!),
            remoteAddress = socket.inetAddress?.hostAddress.orEmpty(),
            socket = socket,
            output = output,
            maxMessageBytes = maxMessageBytes
        )
        connections[connection.connectionId] = connection
        listener.onClientConnected(connection)

        var disconnectReason = "Closed"
        val heartbeatJob = if (heartbeatIntervalMs > 0L) {
            scope.launch {
                while (isActive && running.get() && !connection.isClosed) {
                    delay(heartbeatIntervalMs)
                    if (!running.get() || connection.isClosed) break
                    val missed = connection.incrementAndGetMissedPongs()
                    if (missed > maxMissedPongs) {
                        disconnectReason = "Heartbeat missed $maxMissedPongs pongs"
                        logger.i(TAG, "Closing companion socket ${connection.connectionId} after $maxMissedPongs missed pongs")
                        connection.close(1001, "Heartbeat timeout")
                        break
                    }
                    connection.sendControlFrame(OPCODE_PING, ByteArray(0))
                }
            }
        } else {
            null
        }
        try {
            val fragmentedBuffer = ByteArrayOutputStream()
            var fragmentedOpcode = -1

            while (running.get() && !connection.isClosed) {
                val frame = readFrame(input, maxMessageBytes) ?: break
                connection.recordInboundActivity()
                when (frame.opcode) {
                    OPCODE_CLOSE -> {
                        connection.close(1000, "Client closed")
                        disconnectReason = "Client closed"
                        break
                    }
                    OPCODE_PING -> {
                        connection.sendControlFrame(OPCODE_PONG, frame.payload)
                    }
                    OPCODE_PONG -> Unit
                    OPCODE_TEXT -> {
                        if (frame.fin) {
                            dispatchInboundText(connection, frame.payload)
                        } else {
                            fragmentedOpcode = OPCODE_TEXT
                            fragmentedBuffer.reset()
                            fragmentedBuffer.write(frame.payload)
                        }
                    }
                    OPCODE_CONTINUATION -> {
                        if (fragmentedOpcode != OPCODE_TEXT) {
                            connection.close(1002, "Unexpected continuation frame")
                            disconnectReason = "Protocol error"
                            break
                        }
                        if (fragmentedBuffer.size() + frame.payload.size > maxMessageBytes) {
                            connection.close(1009, "Message exceeds max size ($maxMessageBytes bytes)")
                            disconnectReason = "Message too big"
                            break
                        }
                        fragmentedBuffer.write(frame.payload)
                        if (frame.fin) {
                            val assembled = fragmentedBuffer.toByteArray()
                            fragmentedBuffer.reset()
                            fragmentedOpcode = -1
                            dispatchInboundText(connection, assembled)
                        }
                    }
                    else -> {
                        connection.close(1003, "Only UTF-8 text frames are supported")
                        disconnectReason = "Unsupported frame type"
                        break
                    }
                }
            }
        } catch (e: FrameTooLargeException) {
            connection.close(1009, e.message ?: "Message too large")
            disconnectReason = "Message too large"
        } catch (e: ProtocolException) {
            connection.close(1002, e.message ?: "Protocol error")
            disconnectReason = e.message ?: "Protocol error"
        } catch (_: EOFException) {
            disconnectReason = "EOF"
        } catch (e: IOException) {
            disconnectReason = e.message ?: "I/O closed"
        } finally {
            heartbeatJob?.cancel()
            connections.remove(connection.connectionId)
            connection.closeQuietly()
            listener.onClientDisconnected(connection, disconnectReason)
        }
    }

    private suspend fun dispatchInboundText(connection: CompanionConnection, payload: ByteArray) {
        if (!connection.allowInboundMessage(nowMs(), rateLimitMaxMessages, rateLimitWindowMs)) {
            logger.w(TAG, "Rate limit exceeded by connection ${connection.connectionId}")
            connection.sendText(
                """{"protocolVersion":${CompanionProtocol.VERSION},"type":"error","payload":{"code":"RATE_LIMITED","message":"Message rate limit exceeded","fatal":false}}"""
            )
            return
        }
        val text = payload.toString(Charsets.UTF_8)
        listener.onTextMessage(connection, text)
    }

    private data class HttpHandshake(
        val method: String,
        val path: String,
        val headers: Map<String, String>
    )

    private data class WsFrame(
        val fin: Boolean,
        val opcode: Int,
        val payload: ByteArray
    )

    private class FrameTooLargeException(message: String) : Exception(message)
    private class ProtocolException(message: String) : Exception(message)

    private fun readHttpUpgradeRequest(input: InputStream): HttpHandshake? {
        val headerBytes = ByteArrayOutputStream()
        var matched = 0
        while (headerBytes.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        if (matched != 4) throw ProtocolException("HTTP header exceeded limit or incomplete")

        val lines = headerBytes.toString(Charsets.US_ASCII.name())
            .split("\r\n")
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val reqParts = lines.first().split(' ')
        if (reqParts.size < 3 || !reqParts[0].equals("GET", ignoreCase = true)) {
            throw ProtocolException("Expected HTTP GET WebSocket upgrade")
        }
        val headers = linkedMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                headers[key] = value
            }
        }
        return HttpHandshake(reqParts[0], reqParts[1], headers)
    }

    private fun readFrame(input: InputStream, maxBytes: Int): WsFrame? {
        val b0 = input.read()
        if (b0 == -1) return null
        val b1 = input.read()
        if (b1 == -1) throw EOFException("Unexpected EOF reading frame header")

        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        if (!masked) {
            throw ProtocolException("Client WebSocket frames must be masked per RFC 6455")
        }

        var len = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val hi = readByteOrThrow(input)
            val lo = readByteOrThrow(input)
            len = ((hi shl 8) or lo).toLong()
        } else if (len == 127L) {
            var acc = 0L
            for (i in 0 until 8) {
                acc = (acc shl 8) or readByteOrThrow(input).toLong()
            }
            len = acc
        }

        if (len < 0L || len > maxBytes.toLong()) {
            throw FrameTooLargeException("Frame size $len exceeds max $maxBytes bytes")
        }

        val maskKey = ByteArray(4)
        readFully(input, maskKey)

        val payload = ByteArray(len.toInt())
        if (payload.isNotEmpty()) {
            readFully(input, payload)
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(fin = fin, opcode = opcode, payload = payload)
    }

    private fun readByteOrThrow(input: InputStream): Int {
        val b = input.read()
        if (b == -1) throw EOFException("Unexpected EOF")
        return b
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read == -1) throw EOFException("Unexpected EOF while reading payload")
            offset += read
        }
    }

    private fun writeHttpRejection(output: OutputStream, status: Int, reason: String, detail: String) {
        runCatching {
            val body = detail.toByteArray(Charsets.UTF_8)
            val resp = "HTTP/1.1 $status $reason\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            output.write(resp.toByteArray(Charsets.US_ASCII))
            output.write(body)
            output.flush()
        }
    }

    companion object {
        private const val TAG = "CompanionWsServer"
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val OPCODE_CONTINUATION = 0x0
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA
        private val EXTENSION_ORIGIN_REGEX = Regex("^chrome-extension://[a-z0-9_-]{8,64}$")

        fun normalizeOrigin(raw: String): String = raw.trim().trimEnd('/').lowercase()

        fun isAllowedExtensionOrigin(rawOrigin: String?): Boolean {
            if (rawOrigin.isNullOrBlank()) return false
            val normalized = normalizeOrigin(rawOrigin)
            if (!EXTENSION_ORIGIN_REGEX.matches(normalized)) return false
            val parsed = runCatching { URI(normalized) }.getOrNull() ?: return false
            return parsed.scheme.equals("chrome-extension", ignoreCase = true) &&
                !parsed.host.isNullOrBlank() &&
                parsed.query == null &&
                parsed.fragment == null &&
                parsed.userInfo == null
        }

        fun computeWebSocketAccept(key: String): String {
            val sha1 = MessageDigest.getInstance("SHA-1")
            val digest = sha1.digest((key.trim() + WS_GUID).toByteArray(Charsets.US_ASCII))
            return Base64.getEncoder().encodeToString(digest)
        }
    }
}

data class PendingResumeChallenge(
    val deviceId: String,
    val clientNonce: String,
    val serverNonce: String,
    val createdAtMs: Long
)

class CompanionConnection(
    val connectionId: String,
    val origin: String,
    val remoteAddress: String,
    private val socket: Socket,
    private val output: OutputStream,
    private val maxMessageBytes: Int
) {
    @Volatile
    var authenticatedDeviceId: String? = null

    @Volatile
    var authenticatedAtMs: Long? = null

    @Volatile
    var sessionAesKey: ByteArray? = null

    @Volatile
    var pendingResumeChallenge: PendingResumeChallenge? = null

    private val closed = AtomicBoolean(false)
    private val outboundCounter = AtomicLong(0L)
    private val missedPongCount = AtomicLong(0L)
    private var lastInboundCounter: Long = 0L
    private val inboundCounterLock = Any()
    private val writeLock = Any()
    private val rateLock = Any()
    private val messageTimestamps = ArrayDeque<Long>()

    val isClosed: Boolean
        get() = closed.get() || socket.isClosed

    val isPaired: Boolean
        get() = authenticatedDeviceId != null && sessionAesKey != null

    fun nextOutboundCounter(): Long = outboundCounter.incrementAndGet()

    fun resetCounters() {
        outboundCounter.set(0L)
        synchronized(inboundCounterLock) {
            lastInboundCounter = 0L
        }
    }

    fun <T> withInboundCounterCheck(
        counter: Long,
        onReplay: (lastCounter: Long) -> T,
        onAccept: () -> T
    ): T {
        synchronized(inboundCounterLock) {
            if (counter <= lastInboundCounter) {
                return onReplay(lastInboundCounter)
            }
            val res = onAccept()
            lastInboundCounter = counter
            return res
        }
    }

    fun recordInboundActivity() {
        missedPongCount.set(0L)
    }

    fun incrementAndGetMissedPongs(): Int = missedPongCount.incrementAndGet().toInt()

    fun allowInboundMessage(nowMs: Long, maxMessages: Int, windowMs: Long): Boolean {
        synchronized(rateLock) {
            while (messageTimestamps.isNotEmpty() && nowMs - messageTimestamps.first() > windowMs) {
                messageTimestamps.removeFirst()
            }
            if (messageTimestamps.size >= maxMessages) {
                return false
            }
            messageTimestamps.addLast(nowMs)
            return true
        }
    }

    fun sendText(text: String): Boolean {
        if (isClosed) return false
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > maxMessageBytes) return false
        return sendRawFrame(0x1, bytes)
    }

    fun sendControlFrame(opcode: Int, payload: ByteArray): Boolean {
        if (isClosed) return false
        return sendRawFrame(opcode, payload.take(125).toByteArray())
    }

    private fun sendRawFrame(opcode: Int, payload: ByteArray): Boolean {
        return try {
            synchronized(writeLock) {
                if (isClosed) return false
                val len = payload.size
                val header = ByteArrayOutputStream()
                header.write(0x80 or (opcode and 0x0F))
                when {
                    len < 126 -> header.write(len)
                    len <= 65535 -> {
                        header.write(126)
                        header.write((len shr 8) and 0xFF)
                        header.write(len and 0xFF)
                    }
                    else -> {
                        header.write(127)
                        val len64 = len.toLong()
                        for (shift in 56 downTo 0 step 8) {
                            header.write(((len64 shr shift) and 0xFF).toInt())
                        }
                    }
                }
                output.write(header.toByteArray())
                if (payload.isNotEmpty()) {
                    output.write(payload)
                }
                output.flush()
            }
            true
        } catch (_: IOException) {
            closeQuietly()
            false
        }
    }

    fun close(code: Int = 1000, reason: String = "") {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            val reasonBytes = reason.toByteArray(Charsets.UTF_8).take(120).toByteArray()
            val payload = ByteArray(2 + reasonBytes.size)
            payload[0] = ((code shr 8) and 0xFF).toByte()
            payload[1] = (code and 0xFF).toByte()
            System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.size)
            synchronized(writeLock) {
                val header = byteArrayOf(0x88.toByte(), payload.size.toByte())
                output.write(header)
                output.write(payload)
                output.flush()
            }
        }
        runCatching { socket.close() }
    }

    fun closeQuietly() {
        closed.set(true)
        runCatching { socket.close() }
    }
}
