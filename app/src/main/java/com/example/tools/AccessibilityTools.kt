package com.example.tools

import com.example.accessibility.AccessibilityController
import com.example.accessibility.AppLauncher
import com.example.accessibility.ScrollDirection
import com.example.accessibility.UiTreeSanitizer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class InspectCurrentScreenTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "inspect_current_screen"
    override val description: String =
        "Capture a compact, privacy-masked accessibility snapshot of the currently visible Android screen."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW
    override val timeoutMs: Long = 5_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
    }

    override fun validateInput(args: JsonObject): ValidationResult = ValidationResult.Valid

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val res = controller.inspectCurrentScreen()
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class InspectAccessibleElementsTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "inspect_accessible_elements"
    override val description: String =
        "Find visible accessible UI nodes on screen filtered by text, viewId, or role (button, input, text, checkbox, switch, list)."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW
    override val timeoutMs: Long = 5_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put("description", "Text or contentDescription substring to match")
            }
            putJsonObject("view_id") {
                put("type", "string")
                put("description", "Android resource view ID or substring")
            }
            putJsonObject("role") {
                put("type", "string")
                put("description", "Element role such as button, input, text, checkbox, switch")
            }
        }
    }

    override fun validateInput(args: JsonObject): ValidationResult = ValidationResult.Valid

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim()
        val viewId = (args["view_id"] as? JsonPrimitive)?.contentOrNull?.trim()
        val role = (args["role"] as? JsonPrimitive)?.contentOrNull?.trim()
        val res = controller.findElements(query = query, viewId = viewId, role = role)
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class ClickElementTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "click_element"
    override val description: String =
        "Click an accessible UI element on screen by query, view_id, role, or snapshot index. High-risk targets (send, submit, delete, buy, pay) require user confirmation first."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.HIGH
    override val timeoutMs: Long = 6_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") { put("type", "string") }
            putJsonObject("view_id") { put("type", "string") }
            putJsonObject("role") { put("type", "string") }
            putJsonObject("index") { put("type", "integer") }
        }
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim()
        val viewId = (args["view_id"] as? JsonPrimitive)?.contentOrNull?.trim()
        val index = (args["index"] as? JsonPrimitive)?.intOrNull
        if (query.isNullOrBlank() && viewId.isNullOrBlank() && index == null) {
            return ValidationResult.Invalid("Provide at least one of 'query', 'view_id', or 'index'.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim()
        val viewId = (args["view_id"] as? JsonPrimitive)?.contentOrNull?.trim()
        val role = (args["role"] as? JsonPrimitive)?.contentOrNull?.trim()
        val index = (args["index"] as? JsonPrimitive)?.intOrNull

        val screen = controller.inspectCurrentScreen()
        if (!screen.accessible) {
            return ToolResult(
                success = false,
                output = "Error: ${screen.failureReason ?: "not accessible"}\n${screen.observed}",
                isError = true
            )
        }

        val matchedSnap = screen.snapshot?.nodes?.firstOrNull { node ->
            when {
                index != null -> node.index == index
                !viewId.isNullOrBlank() -> node.viewId.contains(viewId, ignoreCase = true)
                !query.isNullOrBlank() -> node.text.contains(query, ignoreCase = true) ||
                    node.contentDescription.contains(query, ignoreCase = true)
                else -> false
            }
        }

        val riskEval = RiskPolicy.evaluateInteraction(
            toolName = name,
            targetCandidates = listOf(
                query,
                viewId,
                matchedSnap?.text,
                matchedSnap?.contentDescription,
                matchedSnap?.viewId
            ),
            actionDescription = "Click UI element (${matchedSnap?.text?.ifBlank { null } ?: query ?: viewId ?: "index #$index"})",
            approvedActions = ctx.approvedActions
        )
        if (riskEval.requiresConfirmation) {
            ctx.notificationSink.showAlertNotification(
                ctx.taskId,
                "NEMO AI Confirmation Required",
                riskEval.confirmationPrompt
            )
            return ToolResult(
                success = false,
                output = "BLOCKED_BY_RISK_POLICY: ${riskEval.confirmationPrompt}",
                isError = false,
                requiresUserAction = true,
                confirmationPrompt = riskEval.confirmationPrompt,
                confirmationActionSummary = riskEval.actionSummary,
                confirmationRisk = riskEval.riskLevel.name,
                confirmationActionKey = riskEval.actionKey
            )
        }

        val res = controller.clickElement(query = query, viewId = viewId, role = role, index = index)
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class EnterTextTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "enter_text"
    override val description: String =
        "Enter text into an editable UI element on screen. Password fields are masked; send/submit/delete/buy/pay actions require confirmation first."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.HIGH
    override val timeoutMs: Long = 6_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("text") { put("type", "string") }
            putJsonObject("query") { put("type", "string") }
            putJsonObject("view_id") { put("type", "string") }
            putJsonObject("index") { put("type", "integer") }
        }
        put("required", buildJsonArray { add(JsonPrimitive("text")) })
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val text = (args["text"] as? JsonPrimitive)?.contentOrNull
        if (text == null) {
            return ValidationResult.Invalid("Missing required string field 'text'.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val text = (args["text"] as JsonPrimitive).content
        val query = (args["query"] as? JsonPrimitive)?.contentOrNull?.trim()
        val viewId = (args["view_id"] as? JsonPrimitive)?.contentOrNull?.trim()
        val index = (args["index"] as? JsonPrimitive)?.intOrNull

        val screen = controller.inspectCurrentScreen()
        if (!screen.accessible) {
            return ToolResult(
                success = false,
                output = "Error: ${screen.failureReason ?: "not accessible"}\n${screen.observed}",
                isError = true
            )
        }

        val matchedSnap = screen.snapshot?.nodes?.firstOrNull { node ->
            when {
                index != null -> node.index == index
                !viewId.isNullOrBlank() -> node.viewId.contains(viewId, ignoreCase = true)
                !query.isNullOrBlank() -> node.text.contains(query, ignoreCase = true) ||
                    node.contentDescription.contains(query, ignoreCase = true)
                else -> node.editable && node.focused
            }
        }

        val safeTextSummary = if (matchedSnap?.isPassword == true) UiTreeSanitizer.MASKED_PASSWORD else text.take(40)
        val riskEval = RiskPolicy.evaluateInteraction(
            toolName = name,
            targetCandidates = listOf(
                query,
                viewId,
                matchedSnap?.text,
                matchedSnap?.contentDescription,
                matchedSnap?.viewId
            ),
            actionDescription = "Enter '$safeTextSummary' into '${query ?: viewId ?: matchedSnap?.viewId ?: "input"}'",
            approvedActions = ctx.approvedActions
        )
        if (riskEval.requiresConfirmation) {
            ctx.notificationSink.showAlertNotification(
                ctx.taskId,
                "NEMO AI Confirmation Required",
                riskEval.confirmationPrompt
            )
            return ToolResult(
                success = false,
                output = "BLOCKED_BY_RISK_POLICY: ${riskEval.confirmationPrompt}",
                isError = false,
                requiresUserAction = true,
                confirmationPrompt = riskEval.confirmationPrompt,
                confirmationActionSummary = riskEval.actionSummary,
                confirmationRisk = riskEval.riskLevel.name,
                confirmationActionKey = riskEval.actionKey
            )
        }

        val res = controller.enterText(text = text, query = query, viewId = viewId, index = index)
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class ScrollScreenTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "scroll_screen"
    override val description: String = "Scroll the active Android window up, down, left, or right."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW
    override val timeoutMs: Long = 5_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("direction") {
                put("type", "string")
                put("description", "down, up, left, or right")
            }
        }
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val dir = (args["direction"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: "down"
        if (dir !in setOf("down", "up", "left", "right")) {
            return ValidationResult.Invalid("Invalid direction '$dir'. Must be down, up, left, or right.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val dirStr = (args["direction"] as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase() ?: "DOWN"
        val dir = ScrollDirection.entries.firstOrNull { it.name == dirStr } ?: ScrollDirection.DOWN
        val res = controller.scrollScreen(dir)
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class PressBackTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "press_back"
    override val description: String = "Press the Android system Back action via AccessibilityService."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MEDIUM
    override val timeoutMs: Long = 4_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
    }

    override fun validateInput(args: JsonObject): ValidationResult = ValidationResult.Valid

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val res = controller.pressBack()
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}

class LaunchApplicationTool(
    private val appLauncher: AppLauncher
) : AgentTool {
    override val name: String = "launch_application"
    override val description: String = "Launch an installed Android application by app name or package name."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MEDIUM
    override val timeoutMs: Long = 6_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("app") {
                put("type", "string")
                put("description", "App name or package name (e.g. 'Settings' or 'com.android.settings')")
            }
        }
        put("required", buildJsonArray { add(JsonPrimitive("app")) })
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val app = (args["app"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (app.isNullOrBlank()) {
            return ValidationResult.Invalid("Missing required non-empty 'app'.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val appQuery = (args["app"] as JsonPrimitive).content.trim()
        val res = appLauncher.launchApplication(appQuery)
        return ToolResult(
            success = res.success,
            output = res.message,
            isError = !res.success
        )
    }
}

class WaitForConditionTool(
    private val controller: AccessibilityController
) : AgentTool {
    override val name: String = "wait_for_condition"
    override val description: String =
        "Wait with a bounded timeout (up to 30000ms) for a text/viewId node to appear or for the active screen to change."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW
    override val timeoutMs: Long = 35_000L

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("text") { put("type", "string") }
            putJsonObject("view_id") { put("type", "string") }
            putJsonObject("timeout_ms") { put("type", "integer") }
        }
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val timeout = (args["timeout_ms"] as? JsonPrimitive)?.longOrNull ?: 8_000L
        if (timeout !in 250L..30_000L) {
            return ValidationResult.Invalid("'timeout_ms' must be between 250 and 30000.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val text = (args["text"] as? JsonPrimitive)?.contentOrNull?.trim()
        val viewId = (args["view_id"] as? JsonPrimitive)?.contentOrNull?.trim()
        val timeout = (args["timeout_ms"] as? JsonPrimitive)?.longOrNull ?: 8_000L
        val res = controller.waitForCondition(text = text, viewId = viewId, timeoutMs = timeout)
        return ToolResult(
            success = res.success,
            output = if (res.success) res.observed else "Error: ${res.failureReason}\n${res.observed}",
            isError = !res.success
        )
    }
}
