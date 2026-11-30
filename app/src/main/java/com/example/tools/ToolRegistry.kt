package com.example.tools

import com.example.accessibility.AccessibilityController
import com.example.accessibility.AppLauncher
import com.example.ai.FunctionDefinitionDto
import com.example.ai.ToolDefinitionDto
import com.example.browser.BrowserController
import com.example.companion.CompanionGateway
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class ToolRegistry(
    tools: List<AgentTool>,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val toolMap: Map<String, AgentTool> = tools.associateBy { it.name }

    fun allTools(): List<AgentTool> = toolMap.values.toList()

    fun getTool(name: String): AgentTool? = toolMap[name]

    fun toOpenAiTools(): List<ToolDefinitionDto> {
        return toolMap.values.map { tool ->
            ToolDefinitionDto(
                type = "function",
                function = FunctionDefinitionDto(
                    name = tool.name,
                    description = "[Risk: ${tool.riskLevel.name}] ${tool.description}",
                    parameters = tool.inputSchema
                )
            )
        }
    }

    fun validateToolInput(name: String, rawArgsJson: String): Pair<JsonObject?, ValidationResult> {
        val tool = toolMap[name]
            ?: return null to ValidationResult.Invalid("Tool '$name' is not registered.")
        val parsed = runCatching { json.parseToJsonElement(rawArgsJson) as? JsonObject }.getOrNull()
            ?: return null to ValidationResult.Invalid("Arguments for '$name' must be a valid JSON object.")
        return parsed to tool.validateInput(parsed)
    }

    suspend fun executeTool(
        name: String,
        rawArgsJson: String,
        ctx: ToolExecutionContext
    ): ToolResult {
        val tool = toolMap[name]
            ?: return ToolResult(
                success = false,
                output = "Tool '$name' is not registered in NEMO AI.",
                isError = true
            )

        val (args, validation) = validateToolInput(name, rawArgsJson)
        if (validation is ValidationResult.Invalid || args == null) {
            val reason = (validation as? ValidationResult.Invalid)?.reason ?: "Invalid JSON arguments."
            return ToolResult(
                success = false,
                output = "Validation error for '$name': $reason",
                isError = true
            )
        }

        return try {
            withTimeout(tool.timeoutMs) {
                tool.execute(args, ctx)
            }
        } catch (e: TimeoutCancellationException) {
            ToolResult(
                success = false,
                output = "Tool '$name' timed out after ${tool.timeoutMs}ms.",
                isError = true
            )
        } catch (e: Exception) {
            ToolResult(
                success = false,
                output = "Tool '$name' failed: ${e.message ?: "unexpected error"}",
                isError = true
            )
        }
    }

    companion object {
        fun createStage1Registry(
            urlLauncher: UrlLauncher,
            waitSleepFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
        ): ToolRegistry {
            return ToolRegistry(
                listOf(
                    OpenUrlTool(urlLauncher),
                    WaitTool(waitSleepFn),
                    SaveCheckpointTool(),
                    NotifyUserTool(),
                    RequestConfirmationTool(),
                    FinishTaskTool()
                )
            )
        }

        fun createFullRegistry(
            urlLauncher: UrlLauncher,
            accessibilityController: AccessibilityController,
            appLauncher: AppLauncher,
            browserController: BrowserController,
            waitSleepFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
            companionGateway: CompanionGateway? = null
        ): ToolRegistry {
            val baseTools = mutableListOf(
                // Stage 1 tools
                OpenUrlTool(urlLauncher),
                WaitTool(waitSleepFn),
                SaveCheckpointTool(),
                NotifyUserTool(),
                RequestConfirmationTool(),
                FinishTaskTool(),
                // Stage 2 Accessibility & App tools
                InspectCurrentScreenTool(accessibilityController),
                InspectAccessibleElementsTool(accessibilityController),
                ClickElementTool(accessibilityController),
                EnterTextTool(accessibilityController),
                ScrollScreenTool(accessibilityController),
                PressBackTool(accessibilityController),
                LaunchApplicationTool(appLauncher),
                WaitForConditionTool(accessibilityController),
                // Stage 2 Controlled WebView / Hybrid Companion Browser tools
                OpenBrowserTabTool(browserController),
                NavigateBrowserTool(browserController),
                InspectWebpageTool(browserController),
                FindWebElementTool(browserController),
                FillWebInputTool(browserController),
                SelectWebOptionTool(browserController)
            )
            if (companionGateway != null) {
                baseTools.addAll(
                    listOf(
                        ListBrowserTabsTool(companionGateway),
                        SwitchBrowserTabTool(companionGateway),
                        CloseBrowserTabTool(companionGateway)
                    )
                )
            }
            return ToolRegistry(baseTools)
        }
    }
}
