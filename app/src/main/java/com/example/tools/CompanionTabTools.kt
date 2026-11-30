package com.example.tools

import com.example.companion.CompanionGateway
import com.example.companion.CompanionScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class ListBrowserTabsTool(
    private val companionGateway: CompanionGateway
) : AgentTool {
    override val name: String = "list_browser_tabs"
    override val description: String =
        "List open browser tabs in the connected companion browser (requires manage_tabs scope)."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW
    override val timeoutMs: Long = 8_000L
    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
    }

    override fun validateInput(args: JsonObject): ValidationResult = ValidationResult.Valid

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val res = companionGateway.executeRemoteTool(
            toolName = name,
            requiredScope = CompanionScope.MANAGE_TABS,
            args = args,
            timeoutMs = timeoutMs
        ) ?: return ToolResult(
            success = false,
            output = "No companion browser connected.",
            isError = true
        )
        val tabLines = if (res.tabs.isEmpty()) {
            res.observed
        } else {
            res.tabs.joinToString("\n") { t ->
                "[tabId=${t.tabId}${if (t.active) " ACTIVE" else ""}] ${t.title} (${t.url})"
            }
        }
        return ToolResult(success = res.success, output = tabLines, isError = !res.success)
    }
}

class SwitchBrowserTabTool(
    private val companionGateway: CompanionGateway
) : AgentTool {
    override val name: String = "switch_browser_tab"
    override val description: String =
        "Switch active focus to a browser tab by tabId in the connected companion browser."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MEDIUM
    override val timeoutMs: Long = 8_000L
    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("tabId") { put("type", "integer") }
        }
        put("required", buildJsonArray { add(JsonPrimitive("tabId")) })
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val tabId = (args["tabId"] as? JsonPrimitive)?.intOrNull
        if (tabId == null || tabId <= 0) {
            return ValidationResult.Invalid("Missing positive integer 'tabId'.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val res = companionGateway.executeRemoteTool(
            toolName = name,
            requiredScope = CompanionScope.MANAGE_TABS,
            args = args,
            timeoutMs = timeoutMs
        ) ?: return ToolResult(
            success = false,
            output = "No companion browser connected.",
            isError = true
        )
        return ToolResult(success = res.success, output = res.observed, isError = !res.success)
    }
}

class CloseBrowserTabTool(
    private val companionGateway: CompanionGateway
) : AgentTool {
    override val name: String = "close_browser_tab"
    override val description: String =
        "Close a tab in the connected companion browser. Always requires user confirmation first."
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.HIGH
    override val timeoutMs: Long = 8_000L
    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("tabId") { put("type", "integer") }
        }
        put("required", buildJsonArray { add(JsonPrimitive("tabId")) })
    }

    override fun validateInput(args: JsonObject): ValidationResult {
        val tabId = (args["tabId"] as? JsonPrimitive)?.intOrNull
        if (tabId == null || tabId <= 0) {
            return ValidationResult.Invalid("Missing positive integer 'tabId'.")
        }
        return ValidationResult.Valid
    }

    override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolResult {
        val tabId = (args["tabId"] as JsonPrimitive).intOrNull ?: 0
        val riskEval = RiskPolicy.evaluateInteraction(
            toolName = name,
            targetCandidates = listOf("tab:$tabId"),
            actionDescription = "Close browser tab #$tabId",
            approvedActions = ctx.approvedActions,
            forceHighRisk = true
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

        val res = companionGateway.executeRemoteTool(
            toolName = name,
            requiredScope = CompanionScope.MANAGE_TABS,
            args = args,
            timeoutMs = timeoutMs
        ) ?: return ToolResult(
            success = false,
            output = "No companion browser connected.",
            isError = true
        )
        return ToolResult(success = res.success, output = res.observed, isError = !res.success)
    }
}
