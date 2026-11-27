package com.example.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolValidationTest {

    private val registry = ToolRegistry.createStage1Registry(
        urlLauncher = UrlLauncher { true }
    )

    @Test
    fun `registry exposes only the 6 implemented stage 1 tools`() {
        val names = registry.allTools().map { it.name }.toSet()
        assertEquals(
            setOf(
                "open_url",
                "wait",
                "save_checkpoint",
                "notify_user",
                "request_confirmation",
                "finish_task"
            ),
            names
        )
    }

    @Test
    fun `open_url rejects non-http schemes and blank urls`() {
        val tool = registry.getTool("open_url")!!
        assertTrue(tool.validateInput(buildJsonObject { }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("url", "javascript:alert(1)") }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("url", "file:///etc/passwd") }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("url", "https://developer.android.com") }) is ValidationResult.Valid)
    }

    @Test
    fun `wait validates bounded durations`() {
        val tool = registry.getTool("wait")!!
        assertTrue(tool.validateInput(buildJsonObject { }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("seconds", 0) }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("seconds", 301) }).isInvalid())
        assertTrue(tool.validateInput(buildJsonObject { put("seconds", 2) }) is ValidationResult.Valid)
        assertTrue(tool.validateInput(buildJsonObject { put("duration_ms", 250) }) is ValidationResult.Valid)
    }

    @Test
    fun `save_checkpoint notify_user request_confirmation finish_task require mandatory fields`() {
        assertTrue(registry.getTool("save_checkpoint")!!.validateInput(buildJsonObject { put("summary", " ") }).isInvalid())
        assertTrue(registry.getTool("save_checkpoint")!!.validateInput(buildJsonObject { put("summary", "Step 1 ok") }) is ValidationResult.Valid)

        assertTrue(registry.getTool("notify_user")!!.validateInput(buildJsonObject { put("title", "Alert") }).isInvalid())
        assertTrue(
            registry.getTool("notify_user")!!.validateInput(
                buildJsonObject {
                    put("title", "Alert")
                    put("message", "Ready")
                }
            ) is ValidationResult.Valid
        )

        assertTrue(registry.getTool("request_confirmation")!!.validateInput(buildJsonObject { }).isInvalid())
        assertTrue(
            registry.getTool("request_confirmation")!!.validateInput(
                buildJsonObject { put("prompt", "Proceed?") }
            ) is ValidationResult.Valid
        )

        assertTrue(registry.getTool("finish_task")!!.validateInput(buildJsonObject { put("summary", "Done") }).isInvalid())
        assertTrue(
            registry.getTool("finish_task")!!.validateInput(
                buildJsonObject {
                    put("summary", "Done")
                    put("verification_notes", "All checks passed")
                }
            ) is ValidationResult.Valid
        )
    }

    private fun ValidationResult.isInvalid(): Boolean = this is ValidationResult.Invalid
}
