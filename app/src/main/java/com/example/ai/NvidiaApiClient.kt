package com.example.ai

import com.example.settings.SafeLogger
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

interface LlmClient {
    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<ModelInfo>>
    fun streamChatCompletion(
        baseUrl: String,
        apiKey: String,
        request: ChatCompletionRequest
    ): Flow<LlmStreamEvent>
}

class NvidiaOpenAiClient(
    private val okHttpClient: OkHttpClient = createDefaultHttpClient(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    },
    private val retryPolicy: RetryPolicy = RetryPolicy(),
    private val logger: SafeLogger,
    private val rateLimitCoordinator: GlobalRateLimitCoordinator? = null
) : LlmClient {

    override suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<ModelInfo>> {
        if (apiKey.isBlank()) {
            return Result.failure(LlmException.UnauthorizedError("API key is empty. Enter your NVIDIA API key in Settings."))
        }
        if (rateLimitCoordinator?.isInCooldown() == true) {
            val remSec = (rateLimitCoordinator.remainingCooldownMs() / 1000L).coerceAtLeast(1L)
            return Result.failure(
                LlmException.RateLimitError("Global rate-limit cooldown active (${remSec}s remaining).")
            )
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = "$cleanBase/models"
        logger.registerSecret(apiKey)

        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            val req = Request.Builder()
                .url(url)
                .get()
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Accept", "application/json")
                .build()

            try {
                okHttpClient.newCall(req).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val parsed = json.decodeFromString<ModelsResponse>(bodyStr)
                        val models = parsed.data
                            .filter { it.id.isNotBlank() }
                            .sortedBy { it.id }
                        rateLimitCoordinator?.recordSuccess()
                        logger.i(TAG, "Fetched ${models.size} models from $cleanBase")
                        return Result.success(models)
                    }
                    if (response.code == 429) {
                        val retryAfter = response.header("Retry-After")
                        val retryAfterMs = retryPolicy.parseRetryAfterMs(retryAfter)
                        rateLimitCoordinator?.recordRateLimitHit(retryAfterMs, forceCooldown = attempt >= retryPolicy.maxRetries)
                        if (attempt < retryPolicy.maxRetries && rateLimitCoordinator?.isInCooldown() != true) {
                            val delayMs = retryPolicy.waitForRetry(attempt, retryAfter)
                            logger.w(TAG, "429 rate limited on /models; retry ${attempt + 1}/${retryPolicy.maxRetries} after ${delayMs}ms")
                            attempt++
                            continue
                        }
                    }
                    val mapped = mapHttpError(response.code, bodyStr)
                    if (mapped !is LlmException.RateLimitError && response.code >= 500) {
                        rateLimitCoordinator?.recordUnavailable(mapped.message ?: "Provider HTTP ${response.code}")
                    }
                    return Result.failure(mapped)
                }
            } catch (e: SocketTimeoutException) {
                val err = LlmException.TimeoutError(
                    "Connection timed out while contacting $cleanBase/models. Check network or base URL.",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Timeout")
                return Result.failure(err)
            } catch (e: UnknownHostException) {
                val err = LlmException.NetworkError(
                    "Cannot resolve host for $cleanBase. Verify your internet connection and Base URL.",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Host unreachable")
                return Result.failure(err)
            } catch (e: IOException) {
                val err = LlmException.NetworkError(
                    "Network error contacting provider: ${logger.redact(e.message ?: "I/O error")}",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Network error")
                return Result.failure(err)
            } catch (e: Exception) {
                return Result.failure(
                    LlmException.ApiError(
                        -1,
                        "Failed to parse models response: ${logger.redact(e.message ?: "unknown error")}"
                    )
                )
            }
        }
    }

    override fun streamChatCompletion(
        baseUrl: String,
        apiKey: String,
        request: ChatCompletionRequest
    ): Flow<LlmStreamEvent> = flow {
        if (apiKey.isBlank()) {
            throw LlmException.UnauthorizedError("NVIDIA API key is missing. Configure it in Settings.")
        }
        if (rateLimitCoordinator?.isInCooldown() == true) {
            val remSec = (rateLimitCoordinator.remainingCooldownMs() / 1000L).coerceAtLeast(1L)
            throw LlmException.RateLimitError("Global rate-limit cooldown active (${remSec}s remaining).")
        }
        logger.registerSecret(apiKey)

        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = "$cleanBase/chat/completions"
        val payload = json.encodeToString(request)

        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            val httpRequest = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Accept", "text/event-stream")
                .addHeader("Content-Type", "application/json")
                .build()

            val response: Response = try {
                okHttpClient.newCall(httpRequest).execute()
            } catch (e: SocketTimeoutException) {
                val err = LlmException.TimeoutError(
                    "Request timed out waiting for NVIDIA API response. You can resume from the last checkpoint.",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Timeout")
                throw err
            } catch (e: UnknownHostException) {
                val err = LlmException.NetworkError(
                    "Cannot reach $cleanBase. Check your internet connection or Base URL.",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Unreachable")
                throw err
            } catch (e: IOException) {
                val err = LlmException.NetworkError(
                    "Network failure: ${logger.redact(e.message ?: "I/O error")}",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Network failure")
                throw err
            }

            try {
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    if (response.code == 429) {
                        val retryAfter = response.header("Retry-After")
                        val retryAfterMs = retryPolicy.parseRetryAfterMs(retryAfter)
                        val cooldownActivatedMs = rateLimitCoordinator?.recordRateLimitHit(
                            retryAfterMs = retryAfterMs,
                            forceCooldown = attempt >= retryPolicy.maxRetries
                        ) ?: 0L
                        if (cooldownActivatedMs == 0L && attempt < retryPolicy.maxRetries) {
                            val delayMs = retryPolicy.computeDelayMs(attempt, retryAfter)
                            val reason = "Rate limited (HTTP 429). Retrying (${attempt + 1}/${retryPolicy.maxRetries}) in ${delayMs}ms"
                            logger.w(TAG, reason)
                            emit(
                                LlmStreamEvent.Retrying(
                                    attempt = attempt + 1,
                                    maxRetries = retryPolicy.maxRetries,
                                    delayMs = delayMs,
                                    reason = reason
                                )
                            )
                            response.close()
                            retryPolicy.waitForRetry(attempt, retryAfter)
                            attempt++
                            continue
                        }
                    }
                    val mapped = mapHttpError(response.code, errorBody)
                    if (response.code >= 500) {
                        rateLimitCoordinator?.recordUnavailable(mapped.message ?: "Provider HTTP ${response.code}")
                    }
                    throw mapped
                }

                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body ?: throw LlmException.ApiError(response.code, "Empty response body from provider.")

                if (!contentType.contains("text/event-stream", ignoreCase = true) &&
                    contentType.contains("application/json", ignoreCase = true)
                ) {
                    val fullJson = body.string()
                    val parsed = json.decodeFromString<ChatNonStreamResponse>(fullJson)
                    val choice = parsed.choices.firstOrNull()
                    val text = choice?.message?.content.orEmpty()
                    if (text.isNotEmpty()) {
                        emit(LlmStreamEvent.ContentDelta(text))
                    }
                    val accumulator = ToolCallAccumulator(json)
                    choice?.message?.toolCalls?.let { accumulator.applyCompleteToolCalls(it) }
                    val toolCalls = accumulator.build()
                    val usage = parsed.usage
                    val promptTokens = usage?.promptTokens ?: estimateTokens(payload)
                    val completionTokens = usage?.completionTokens ?: estimateTokens(text)
                    val totalTokens = usage?.totalTokens ?: (promptTokens + completionTokens)
                    rateLimitCoordinator?.recordSuccess()
                    emit(
                        LlmStreamEvent.Completed(
                            ChatCompletionResult(
                                assistantContent = text,
                                toolCalls = toolCalls,
                                promptTokens = promptTokens,
                                completionTokens = completionTokens,
                                totalTokens = totalTokens,
                                finishReason = choice?.finishReason
                            )
                        )
                    )
                    return@flow
                }

                val source = body.source()
                val contentBuilder = StringBuilder()
                val toolAccumulator = ToolCallAccumulator(json)
                var finishReason: String? = null
                var usageDto: UsageDto? = null

                while (!source.exhausted()) {
                    coroutineContext.ensureActive()
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank() || line.startsWith(":")) continue
                    if (!line.startsWith("data:")) continue
                    val dataPayload = line.removePrefix("data:").trim()
                    if (dataPayload == "[DONE]") break

                    val chunk = runCatching {
                        json.decodeFromString<ChatStreamChunk>(dataPayload)
                    }.getOrNull() ?: continue

                    chunk.usage?.let { usageDto = it }
                    val choice = chunk.choices.firstOrNull() ?: continue
                    choice.finishReason?.let { finishReason = it }

                    val delta = choice.delta
                    if (!delta.content.isNullOrEmpty()) {
                        contentBuilder.append(delta.content)
                        emit(LlmStreamEvent.ContentDelta(delta.content))
                    }
                    delta.toolCalls?.forEach { tcDelta ->
                        toolAccumulator.applyDelta(tcDelta)
                        emit(
                            LlmStreamEvent.ToolCallDelta(
                                index = tcDelta.index,
                                id = tcDelta.id,
                                name = tcDelta.function?.name,
                                argumentsChunk = tcDelta.function?.arguments.orEmpty()
                            )
                        )
                    }
                }

                val fullContent = contentBuilder.toString()
                val toolCalls = toolAccumulator.build()
                val promptTokens = usageDto?.promptTokens ?: estimateTokens(payload)
                val completionTokens = usageDto?.completionTokens ?: estimateTokens(
                    fullContent + toolCalls.joinToString("") { it.name + it.argumentsJson }
                )
                val totalTokens = usageDto?.totalTokens ?: (promptTokens + completionTokens)

                rateLimitCoordinator?.recordSuccess()
                emit(
                    LlmStreamEvent.Completed(
                        ChatCompletionResult(
                            assistantContent = fullContent,
                            toolCalls = toolCalls,
                            promptTokens = promptTokens,
                            completionTokens = completionTokens,
                            totalTokens = totalTokens,
                            finishReason = finishReason
                        )
                    )
                )
                return@flow
            } catch (e: SocketTimeoutException) {
                val err = LlmException.TimeoutError(
                    "Stream timed out while reading response from NVIDIA API.",
                    e
                )
                rateLimitCoordinator?.recordUnavailable(err.message ?: "Stream timeout")
                throw err
            } finally {
                response.close()
            }
        }
    }

    private fun mapHttpError(statusCode: Int, rawBody: String): LlmException {
        val providerMsg = extractErrorMessage(rawBody)
        val safeMsg = logger.redact(providerMsg)
        return when (statusCode) {
            401, 403 -> LlmException.UnauthorizedError(
                "Authentication failed (HTTP $statusCode). Verify your NVIDIA API key in Settings."
            )
            429 -> LlmException.RateLimitError(
                "Rate limited by NVIDIA API (HTTP 429) after ${retryPolicy.maxRetries} retries. $safeMsg"
            )
            400, 413, 422 -> {
                val lower = safeMsg.lowercase()
                if (lower.contains("context") || lower.contains("token") || lower.contains("maximum") || lower.contains("too long")) {
                    LlmException.ContextLengthError(
                        "Context length exceeded: $safeMsg. Try starting a fresh task or reducing step history."
                    )
                } else {
                    LlmException.ApiError(statusCode, "Provider rejected request (HTTP $statusCode): $safeMsg")
                }
            }
            else -> LlmException.ApiError(
                statusCode,
                "Provider error (HTTP $statusCode): ${safeMsg.ifBlank { "Unexpected response" }}"
            )
        }
    }

    private fun extractErrorMessage(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        val parsed = runCatching { json.decodeFromString<ApiErrorEnvelope>(rawBody) }.getOrNull()
        val msg = parsed?.error?.message ?: parsed?.message ?: parsed?.detail
        return (msg ?: rawBody).take(300).trim()
    }

    private fun estimateTokens(text: String): Int = (text.length / 4).coerceAtLeast(1)

    companion object {
        private const val TAG = "NvidiaOpenAiClient"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun createDefaultHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
