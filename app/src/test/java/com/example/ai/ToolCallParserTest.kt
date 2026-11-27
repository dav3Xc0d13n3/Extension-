package com.example.ai

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallParserTest {

    @Test
    fun `assembles streamed tool call chunks across multiple deltas and indices`() {
        val accumulator = ToolCallAccumulator()

        accumulator.applyDelta(
            StreamToolCallDelta(
                index = 0,
                id = "call_1",
                type = "function",
                function = StreamFunctionDelta(name = "open_", arguments = "{\"url\":")
            )
        )
        accumulator.applyDelta(
            StreamToolCallDelta(
                index = 0,
                function = StreamFunctionDelta(name = "url", arguments = "\"https://example.com\"}")
            )
        )
        accumulator.applyDelta(
            StreamToolCallDelta(
                index = 1,
                id = "call_2",
                type = "function",
                function = StreamFunctionDelta(name = "notify_user", arguments = "{\"title\":\"Hi\",\"message\":\"Done\"}")
            )
        )

        val parsed = accumulator.build()
        assertEquals(2, parsed.size)

        assertEquals("call_1", parsed[0].id)
        assertEquals("open_url", parsed[0].name)
        assertNull(parsed[0].parseError)
        assertEquals(
            "https://example.com",
            (parsed[0].parsedArguments?.get("url") as? JsonPrimitive)?.contentOrNull
        )

        assertEquals("call_2", parsed[1].id)
        assertEquals("notify_user", parsed[1].name)
        assertNull(parsed[1].parseError)
        assertEquals(
            "Done",
            (parsed[1].parsedArguments?.get("message") as? JsonPrimitive)?.contentOrNull
        )
    }

    @Test
    fun `flags malformed JSON arguments cleanly without throwing`() {
        val parsed = ToolCallAccumulator.parseToolCall(
            id = "call_bad",
            name = "wait",
            argumentsJson = "{\"seconds\": "
        )
        assertNull(parsed.parsedArguments)
        assertNotNull(parsed.parseError)
        assertTrue(parsed.parseError!!.contains("Invalid JSON"))
    }

    @Test
    fun `parses non-streamed tool calls cleanly`() {
        val accumulator = ToolCallAccumulator()
        accumulator.applyCompleteToolCalls(
            listOf(
                ToolCallDto(
                    id = "call_finish",
                    function = FunctionCallDto(
                        name = "finish_task",
                        arguments = """{"summary":"All done","verification_notes":"Checked"}"""
                    )
                )
            )
        )
        val result = accumulator.build()
        assertEquals(1, result.size)
        assertEquals("finish_task", result[0].name)
        assertNull(result[0].parseError)
    }
}
