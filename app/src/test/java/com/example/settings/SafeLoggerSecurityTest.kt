package com.example.settings

import com.example.ai.ChatCompletionRequest
import com.example.ai.ChatMessageDto
import com.example.ai.NvidiaOpenAiClient
import com.example.ai.RetryPolicy
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SafeLoggerSecurityTest {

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
    fun `api key never appears in any logged output even when echoed in errors`() = runTest {
        val secretKey = "nvapi-super-secret-test-key-987654321"
        val capturedLogs = mutableListOf<String>()
        val logger = SafeLogger { level, tag, message ->
            capturedLogs.add("[$level][$tag] $message")
        }
        logger.registerSecret(secretKey)

        logger.i("Test", "Using Authorization: Bearer $secretKey for request")
        logger.e("Test", "Failure with key", RuntimeException("Rejected $secretKey"))

        val client = NvidiaOpenAiClient(
            retryPolicy = RetryPolicy(maxRetries = 1, sleeper = { }),
            logger = logger
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("""{"error":{"message":"Echoed $secretKey in upstream error"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":[{"id":"nvidia/llama-3.1-nemotron-70b-instruct"}]}""")
        )

        var streamErrorMsg = ""
        try {
            client.streamChatCompletion(
                baseUrl = server.url("/v1").toString(),
                apiKey = secretKey,
                request = ChatCompletionRequest(
                    model = "nvidia/llama-3.1-nemotron-70b-instruct",
                    messages = listOf(ChatMessageDto(role = "user", content = "hello"))
                )
            ).toList()
        } catch (t: Throwable) {
            streamErrorMsg = t.message.orEmpty()
        }

        client.fetchModels(server.url("/v1").toString(), secretKey)

        assertTrue(capturedLogs.isNotEmpty())
        capturedLogs.forEach { logLine ->
            assertFalse("Secret leaked into log: $logLine", logLine.contains(secretKey))
        }
        assertFalse("Secret leaked into error message: $streamErrorMsg", streamErrorMsg.contains(secretKey))
    }
}
