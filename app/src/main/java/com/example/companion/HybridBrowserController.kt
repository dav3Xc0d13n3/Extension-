package com.example.companion

import android.view.ViewGroup
import com.example.browser.BrowserActionResult
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.browser.UnsavedWorkReport
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * BrowserController backend that routes browser operations to a paired Chrome/Kiwi
 * companion extension over encrypted WebSocket when connected, and transparently
 * falls back to the on-device WebViewBrowserController when disconnected.
 */
class HybridBrowserController(
    private val webViewFallback: BrowserController,
    private val companionGateway: CompanionGateway
) : BrowserController {

    override val liveState: StateFlow<BrowserLiveState>
        get() = webViewFallback.liveState

    private fun useCompanion(): Boolean = companionGateway.hasConnectedDevice()

    override suspend fun openUrl(url: String): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.openUrl(url)
        val res = companionGateway.executeRemoteTool(
            toolName = "navigate_browser",
            requiredScope = CompanionScope.NAVIGATE,
            args = buildJsonObject { put("url", url) }
        ) ?: return webViewFallback.openUrl(url)
        return res.toBrowserActionResult()
    }

    override suspend fun inspectPage(maxTextChars: Int): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.inspectPage(maxTextChars)
        val res = companionGateway.executeRemoteTool(
            toolName = "inspect_webpage",
            requiredScope = CompanionScope.READ_PAGE_CONTEXT,
            args = buildJsonObject { put("maxTextChars", maxTextChars) }
        ) ?: return webViewFallback.inspectPage(maxTextChars)
        return res.toBrowserActionResult()
    }

    override suspend fun findElement(query: String?, selector: String?): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.findElement(query, selector)
        val res = companionGateway.executeRemoteTool(
            toolName = "find_web_element",
            requiredScope = CompanionScope.READ_PAGE_CONTEXT,
            args = buildJsonObject {
                if (query != null) put("query", query)
                if (selector != null) put("selector", selector)
            }
        ) ?: return webViewFallback.findElement(query, selector)
        return res.toBrowserActionResult()
    }

    override suspend fun fillInput(
        value: String,
        selector: String?,
        query: String?,
        submit: Boolean
    ): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.fillInput(value, selector, query, submit)
        val res = companionGateway.executeRemoteTool(
            toolName = "fill_web_input",
            requiredScope = CompanionScope.INTERACT,
            args = buildJsonObject {
                put("value", value)
                if (selector != null) put("selector", selector)
                if (query != null) put("query", query)
                put("submit", false) // Never auto-submit in companion extension
            }
        ) ?: return webViewFallback.fillInput(value, selector, query, submit)
        return res.toBrowserActionResult()
    }

    override suspend fun selectOption(
        optionValueOrText: String,
        selector: String?,
        query: String?
    ): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.selectOption(optionValueOrText, selector, query)
        val res = companionGateway.executeRemoteTool(
            toolName = "select_web_option",
            requiredScope = CompanionScope.INTERACT,
            args = buildJsonObject {
                put("option", optionValueOrText)
                if (selector != null) put("selector", selector)
                if (query != null) put("query", query)
            }
        ) ?: return webViewFallback.selectOption(optionValueOrText, selector, query)
        return res.toBrowserActionResult()
    }

    override suspend fun click(selector: String?, query: String?): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.click(selector, query)
        val res = companionGateway.executeRemoteTool(
            toolName = "click_web_element",
            requiredScope = CompanionScope.INTERACT,
            args = buildJsonObject {
                if (selector != null) put("selector", selector)
                if (query != null) put("query", query)
            }
        ) ?: return webViewFallback.click(selector, query)
        return res.toBrowserActionResult()
    }

    override suspend fun scroll(direction: String, pixels: Int): BrowserActionResult {
        if (!useCompanion()) return webViewFallback.scroll(direction, pixels)
        val res = companionGateway.executeRemoteTool(
            toolName = "scroll_web_page",
            requiredScope = CompanionScope.INTERACT,
            args = buildJsonObject {
                put("direction", direction)
                put("pixels", pixels)
            }
        ) ?: return webViewFallback.scroll(direction, pixels)
        return res.toBrowserActionResult()
    }

    override suspend fun evaluateInPage(script: String): BrowserActionResult {
        return webViewFallback.evaluateInPage(script)
    }

    override suspend fun checkUnsavedWork(): UnsavedWorkReport = webViewFallback.checkUnsavedWork()

    override suspend fun pingPageResponsive(timeoutMs: Long): Boolean =
        webViewFallback.pingPageResponsive(timeoutMs)

    override suspend fun detectLoginRequiredHeuristic(): Boolean =
        webViewFallback.detectLoginRequiredHeuristic()

    override suspend fun reloadIfSafe(force: Boolean): BrowserActionResult =
        webViewFallback.reloadIfSafe(force)

    override suspend fun closeTabByUser() = webViewFallback.closeTabByUser()

    override suspend fun clearBrowserData() = webViewFallback.clearBrowserData()

    override fun attachToContainer(container: ViewGroup) = webViewFallback.attachToContainer(container)

    override fun detachFromContainer(container: ViewGroup) = webViewFallback.detachFromContainer(container)

    suspend fun listCompanionTabs(): ToolResultPayload? =
        companionGateway.executeRemoteTool(
            toolName = "list_browser_tabs",
            requiredScope = CompanionScope.MANAGE_TABS,
            args = JsonObject(emptyMap())
        )

    suspend fun switchCompanionTab(tabId: Int): ToolResultPayload? =
        companionGateway.executeRemoteTool(
            toolName = "switch_browser_tab",
            requiredScope = CompanionScope.MANAGE_TABS,
            args = buildJsonObject { put("tabId", tabId) }
        )

    suspend fun closeCompanionTab(tabId: Int): ToolResultPayload? =
        companionGateway.executeRemoteTool(
            toolName = "close_browser_tab",
            requiredScope = CompanionScope.MANAGE_TABS,
            args = buildJsonObject { put("tabId", tabId) }
        )

    private fun ToolResultPayload.toBrowserActionResult(): BrowserActionResult = BrowserActionResult(
        success = success,
        failureReason = failureReason,
        observed = observed,
        snapshot = snapshot,
        matches = matches,
        requiresUserManualAction = requiresUserManualAction
    )
}
