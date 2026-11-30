package com.example.accessibility

import kotlinx.coroutines.flow.StateFlow

interface AccessibilityController {
    val isServiceEnabled: StateFlow<Boolean>

    fun refreshEnabledState(): Boolean
    fun openAccessibilitySettings(): Boolean

    suspend fun inspectCurrentScreen(): AccessibilityOpResult

    suspend fun findElements(
        query: String? = null,
        viewId: String? = null,
        role: String? = null
    ): AccessibilityOpResult

    suspend fun clickElement(
        query: String? = null,
        viewId: String? = null,
        role: String? = null,
        index: Int? = null
    ): AccessibilityOpResult

    suspend fun enterText(
        text: String,
        query: String? = null,
        viewId: String? = null,
        index: Int? = null
    ): AccessibilityOpResult

    suspend fun scrollScreen(direction: ScrollDirection): AccessibilityOpResult

    suspend fun pressBack(): AccessibilityOpResult

    suspend fun waitForCondition(
        text: String? = null,
        viewId: String? = null,
        timeoutMs: Long = 10_000L
    ): AccessibilityOpResult
}
