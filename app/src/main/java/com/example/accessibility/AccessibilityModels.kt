package com.example.accessibility

import kotlinx.serialization.Serializable

@Serializable
data class AccessibleNodeSnapshot(
    val index: Int,
    val role: String,
    val text: String,
    val contentDescription: String = "",
    val viewId: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val isPassword: Boolean = false,
    val focused: Boolean = false,
    val bounds: String = ""
)

@Serializable
data class ScreenHierarchySnapshot(
    val packageName: String,
    val windowTitle: String = "",
    val accessible: Boolean,
    val nodes: List<AccessibleNodeSnapshot> = emptyList(),
    val maskedPasswordCount: Int = 0,
    val truncated: Boolean = false,
    val summaryText: String
)

data class AccessibilityOpResult(
    val success: Boolean,
    val failureReason: String? = null,
    val observed: String,
    val accessible: Boolean = true,
    val snapshot: ScreenHierarchySnapshot? = null,
    val matchedTargetLabel: String? = null
)

enum class ScrollDirection {
    DOWN,
    UP,
    LEFT,
    RIGHT
}
