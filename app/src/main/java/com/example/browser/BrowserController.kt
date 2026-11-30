package com.example.browser

import android.view.ViewGroup
import kotlinx.coroutines.flow.StateFlow

interface BrowserController {
    val liveState: StateFlow<BrowserLiveState>

    suspend fun openUrl(url: String): BrowserActionResult
    suspend fun inspectPage(maxTextChars: Int = 2500): BrowserActionResult
    suspend fun findElement(query: String? = null, selector: String? = null): BrowserActionResult
    suspend fun fillInput(
        value: String,
        selector: String? = null,
        query: String? = null,
        submit: Boolean = false
    ): BrowserActionResult

    suspend fun selectOption(
        optionValueOrText: String,
        selector: String? = null,
        query: String? = null
    ): BrowserActionResult

    suspend fun click(selector: String? = null, query: String? = null): BrowserActionResult
    suspend fun scroll(direction: String, pixels: Int = 600): BrowserActionResult
    suspend fun evaluateInPage(script: String): BrowserActionResult

    suspend fun checkUnsavedWork(): UnsavedWorkReport
    suspend fun pingPageResponsive(timeoutMs: Long = 2500L): Boolean
    suspend fun detectLoginRequiredHeuristic(): Boolean
    suspend fun reloadIfSafe(force: Boolean = false): BrowserActionResult
    suspend fun closeTabByUser()
    suspend fun clearBrowserData() {}

    fun attachToContainer(container: ViewGroup)
    fun detachFromContainer(container: ViewGroup)
}
