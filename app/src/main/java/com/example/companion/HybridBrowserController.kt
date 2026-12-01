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
    private val companionGateway: CompanionGateway,
    private val allowWebViewFallbackProvider: () -> Boolean = { false }
) : BrowserController {

    override val liveState: StateFlow<BrowserLiveState>
        get() = webViewFallback.liveState

    private suspend fun routeOrFallback(
        remoteCall: suspend () -> ToolResultPayload?,
        localCall: suspend () -> BrowserActionResult
    ): BrowserActionResult {
        if (companionGateway.hasConnectedDevice()) {
            val res = remoteCall()
            if (res != null) return res.toBrowserActionResult()
            return if (allowWebViewFallbackProvider()) {
                localCall()
            } else {
                BrowserActionResult(
                    success = false,
                    failureReason = "COMPANION_DISCONNECTED",
                    observed = "Companion browser disconnected mid-operation. Waiting to reconnect or enable WebView fallback in Settings."
                )
            }
        }
        if (companionGateway.hasPairedActiveDevices() && !allowWebViewFallbackProvider()) {
            return BrowserActionResult(
                success = false,
                failureReason = "COMPANION_DISCONNECTED",
                observed = "Companion browser is disconnected. Open Chrome/Kiwi to reconnect or enable WebView fallback in Settings."
            )
        }
        return localCall()
    }

    override suspend fun openUrl(url: String): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "navigate_browser",
                requiredScope = CompanionScope.NAVIGATE,
                args = buildJsonObject { put("url", url) }
            )
        },
        localCall = { webViewFallback.openUrl(url) }
    )

    override suspend fun inspectPage(maxTextChars: Int): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "inspect_webpage",
                requiredScope = CompanionScope.READ_PAGE_CONTEXT,
                args = buildJsonObject { put("maxTextChars", maxTextChars) }
            )
        },
        localCall = { webViewFallback.inspectPage(maxTextChars) }
    )

    override suspend fun findElement(query: String?, selector: String?): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "find_web_element",
                requiredScope = CompanionScope.READ_PAGE_CONTEXT,
                args = buildJsonObject {
                    if (query != null) put("query", query)
                    if (selector != null) put("selector", selector)
                }
            )
        },
        localCall = { webViewFallback.findElement(query, selector) }
    )

    override suspend fun fillInput(
        value: String,
        selector: String?,
        query: String?,
        submit: Boolean
    ): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "fill_web_input",
                requiredScope = CompanionScope.INTERACT,
                args = buildJsonObject {
                    put("value", value)
                    if (selector != null) put("selector", selector)
                    if (query != null) put("query", query)
                    put("submit", false) // Never auto-submit in companion extension
                }
            )
        },
        localCall = { webViewFallback.fillInput(value, selector, query, submit) }
    )

    override suspend fun selectOption(
        optionValueOrText: String,
        selector: String?,
        query: String?
    ): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "select_web_option",
                requiredScope = CompanionScope.INTERACT,
                args = buildJsonObject {
                    put("option", optionValueOrText)
                    if (selector != null) put("selector", selector)
                    if (query != null) put("query", query)
                }
            )
        },
        localCall = { webViewFallback.selectOption(optionValueOrText, selector, query) }
    )

    override suspend fun click(selector: String?, query: String?): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "click_web_element",
                requiredScope = CompanionScope.INTERACT,
                args = buildJsonObject {
                    if (selector != null) put("selector", selector)
                    if (query != null) put("query", query)
                }
            )
        },
        localCall = { webViewFallback.click(selector, query) }
    )

    override suspend fun scroll(direction: String, pixels: Int): BrowserActionResult = routeOrFallback(
        remoteCall = {
            companionGateway.executeRemoteTool(
                toolName = "scroll_web_page",
                requiredScope = CompanionScope.INTERACT,
                args = buildJsonObject {
                    put("direction", direction)
                    put("pixels", pixels)
                }
            )
        },
        localCall = { webViewFallback.scroll(direction, pixels) }
    )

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
