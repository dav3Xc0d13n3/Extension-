package com.example.ai

import com.example.settings.SafeLogger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RetryPolicyTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `computes Retry-After seconds and exponential backoff with jitter`() {
        val policy = RetryPolicy(
            maxRetries = 3,
            baseDelayMs = 1000L,
            maxDelayMs = 30_000L,
            jitterProvider = { 0.5 } // multiplier = 0.75 + 0.25 = 1.0
        )

        assertEquals(5000L, policy.computeDelayMs(0, "5"))
        assertEquals(1000L, policy.computeDelayMs(0, null))
        assertEquals(2000L, policy.computeDelayMs(1, null))
        assertEquals(4000L, policy.computeDelayMs(2, null))
    }

    @Test
    fun `429 backoff stops after max 3 retries and does not loop forever`() = runTest {
        val delaysObserved = mutableListOf<Long>()
        val policy = RetryPolicy(
            maxRetries = 3,
            baseDelayMs = 100L,
            maxDelayMs = 1000L,
            jitterProvider = { 0.0 },
            sleeper = { ms -> delaysObserved.add(ms) }
        )
        val client = NvidiaOpenAiClient(
            retryPolicy = policy,
            logger = SafeLogger { _, _, _ -> }
        )

        repeat(6) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(429)
                    .addHeader("Retry-After", "1")
                    .setBody("""{"error":{"message":"Too many requests"}}""")
            )
        }

        var caughtError: Throwable? = null
        val events = mutableListOf<LlmStreamEvent>()
        try {
            client.streamChatCompletion(
                baseUrl = server.url("/v1").toString(),
                apiKey = "nvapi-test-key",
                request = ChatCompletionRequest(
                    model = "meta/llama-3.1-8b-instruct",
                    messages = listOf(ChatMessageDto(role = "user", content = "hi"))
                )
            ).toList(events)
        } catch (t: Throwable) {
            caughtError = t
        }

        // Initial attempt + 3 retries = 4 total HTTP calls
        assertEquals(4, server.requestCount)
        assertEquals(3, delaysObserved.size)
        assertEquals(3, events.filterIsInstance<LlmStreamEvent.Retrying>().size)
        assertTrue(caughtError is LlmException.RateLimitError)
    }

    @Test
    fun `401 unauthorized does not retry and surfaces clear message`() = runTest {
        val policy = RetryPolicy(maxRetries = 3, sleeper = { })
        val client = NvidiaOpenAiClient(
            retryPolicy = policy,
            logger = SafeLogger { _, _, _ -> }
        )
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid key"}}"""))

        val result = client.fetchModels(server.url("/v1").toString(), "nvapi-bad")
        assertTrue(result.isFailure)
        assertEquals(1, server.requestCount)
        assertTrue(result.exceptionOrNull() is LlmException.UnauthorizedError)
    }

    @Test
    fun `400 context length maps to ContextLengthError`() = runTest {
        val client = NvidiaOpenAiClient(logger = SafeLogger { _, _, _ -> })
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error":{"message":"This model's maximum context length is 8192 tokens"}}""")
        )

        var caught: Throwable? = null
        try {
            client.streamChatCompletion(
                baseUrl = server.url("/v1").toString(),
                apiKey = "nvapi-test",
                request = ChatCompletionRequest(
                    model = "test-model",
                    messages = listOf(ChatMessageDto(role = "user", content = "hi"))
                )
            ).toList()
        } catch (t: Throwable) {
            caught = t
        }
        assertTrue(caught is LlmException.ContextLengthError)
    }
}
