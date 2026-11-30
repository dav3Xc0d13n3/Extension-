package com.example.accessibility

import android.graphics.Rect
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo

interface UiNodeAdapter {
    val className: String?
    val text: String?
    val contentDescription: String?
    val hintText: String?
    val viewIdResourceName: String?
    val isVisibleToUser: Boolean
    val isClickable: Boolean
    val isEditable: Boolean
    val isScrollable: Boolean
    val isPassword: Boolean
    val isFocused: Boolean
    val inputType: Int
    val boundsString: String
    val childCount: Int
    fun childAt(index: Int): UiNodeAdapter?
}

class AndroidUiNodeAdapter(private val node: AccessibilityNodeInfo) : UiNodeAdapter {
    override val className: String? get() = node.className?.toString()
    override val text: String? get() = node.text?.toString()
    override val contentDescription: String? get() = node.contentDescription?.toString()
    override val hintText: String? get() = node.hintText?.toString()
    override val viewIdResourceName: String? get() = node.viewIdResourceName
    override val isVisibleToUser: Boolean get() = node.isVisibleToUser
    override val isClickable: Boolean get() = node.isClickable
    override val isEditable: Boolean get() = node.isEditable
    override val isScrollable: Boolean get() = node.isScrollable
    override val isPassword: Boolean get() = node.isPassword
    override val isFocused: Boolean get() = node.isFocused
    override val inputType: Int get() = node.inputType
    override val boundsString: String
        get() {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            return "[${rect.left},${rect.top},${rect.right},${rect.bottom}]"
        }
    override val childCount: Int get() = node.childCount
    override fun childAt(index: Int): UiNodeAdapter? =
        node.getChild(index)?.let { AndroidUiNodeAdapter(it) }
}

object UiTreeSanitizer {
    const val DEFAULT_MAX_NODES = 40
    const val DEFAULT_MAX_CHARS = 3500
    const val MASKED_PASSWORD = "[REDACTED PASSWORD]"

    fun buildCompactSnapshot(
        root: UiNodeAdapter?,
        packageName: String,
        windowTitle: String = "",
        maxNodes: Int = DEFAULT_MAX_NODES,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): ScreenHierarchySnapshot {
        if (root == null) {
            return ScreenHierarchySnapshot(
                packageName = packageName.ifBlank { "unknown" },
                windowTitle = windowTitle,
                accessible = false,
                nodes = emptyList(),
                summaryText = "not accessible: active window exposes no accessible UI hierarchy for package '${packageName.ifBlank { "unknown" }}'."
            )
        }

        val collected = mutableListOf<AccessibleNodeSnapshot>()
        var maskedPasswords = 0
        var totalRelevantSeen = 0
        var truncated = false
        var visited = 0
        val maxVisit = 400

        fun traverse(node: UiNodeAdapter) {
            if (visited >= maxVisit) {
                truncated = true
                return
            }
            visited++
            if (!node.isVisibleToUser) return

            val passwordField = isPasswordNode(node)
            val rawText = node.text?.trim().orEmpty()
            val rawDesc = node.contentDescription?.trim().orEmpty()
            val rawHint = node.hintText?.trim().orEmpty()
            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val role = deriveRole(node.className)

            val safeText = when {
                passwordField -> {
                    maskedPasswords++
                    MASKED_PASSWORD
                }
                rawText.isNotEmpty() -> rawText.take(120)
                rawHint.isNotEmpty() && node.isEditable -> "hint:${rawHint.take(80)}"
                else -> ""
            }
            val safeDesc = if (passwordField) "" else rawDesc.take(100)

            val isRelevant = node.isClickable ||
                node.isEditable ||
                node.isScrollable ||
                passwordField ||
                safeText.isNotEmpty() ||
                safeDesc.isNotEmpty()

            if (isRelevant) {
                totalRelevantSeen++
                if (collected.size < maxNodes) {
                    collected.add(
                        AccessibleNodeSnapshot(
                            index = collected.size,
                            role = role,
                            text = safeText,
                            contentDescription = safeDesc,
                            viewId = viewId,
                            clickable = node.isClickable,
                            editable = node.isEditable,
                            scrollable = node.isScrollable,
                            isPassword = passwordField,
                            focused = node.isFocused,
                            bounds = node.boundsString
                        )
                    )
                } else {
                    truncated = true
                }
            }

            for (i in 0 until node.childCount) {
                if (collected.size >= maxNodes && visited >= maxVisit) {
                    truncated = true
                    break
                }
                val child = node.childAt(i) ?: continue
                traverse(child)
            }
        }

        traverse(root)

        if (collected.isEmpty()) {
            return ScreenHierarchySnapshot(
                packageName = packageName.ifBlank { "unknown" },
                windowTitle = windowTitle,
                accessible = false,
                nodes = emptyList(),
                maskedPasswordCount = maskedPasswords,
                summaryText = "not accessible: app '${packageName.ifBlank { "unknown" }}' exposed 0 visible accessible nodes. Ask the user to complete this step manually."
            )
        }

        val sb = StringBuilder()
        sb.append("App: ").append(packageName.ifBlank { "unknown" })
        if (windowTitle.isNotBlank()) sb.append(" | Window: ").append(windowTitle.take(80))
        sb.append(" | Visible nodes: ").append(collected.size)
        if (maskedPasswords > 0) sb.append(" (masked passwords: ").append(maskedPasswords).append(")")
        sb.append("\n")

        val keptNodes = mutableListOf<AccessibleNodeSnapshot>()
        for (item in collected) {
            val line = formatNodeLine(item)
            if (sb.length + line.length + 40 > maxChars) {
                truncated = true
                break
            }
            sb.append(line).append("\n")
            keptNodes.add(item)
        }
        if (truncated || totalRelevantSeen > keptNodes.size) {
            sb.append("... [snapshot capped at ${keptNodes.size} nodes]")
        }

        return ScreenHierarchySnapshot(
            packageName = packageName.ifBlank { "unknown" },
            windowTitle = windowTitle,
            accessible = true,
            nodes = keptNodes,
            maskedPasswordCount = maskedPasswords,
            truncated = truncated || totalRelevantSeen > keptNodes.size,
            summaryText = sb.toString().trim()
        )
    }

    fun isPasswordNode(node: UiNodeAdapter): Boolean {
        if (node.isPassword) return true
        val variation = node.inputType and InputType.TYPE_MASK_VARIATION
        val cls = node.inputType and InputType.TYPE_MASK_CLASS
        return (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    fun deriveRole(className: String?): String {
        val simple = className?.substringAfterLast('.')?.trim().orEmpty()
        return when {
            simple.contains("Button", ignoreCase = true) -> "button"
            simple.contains("EditText", ignoreCase = true) -> "input"
            simple.contains("CheckBox", ignoreCase = true) -> "checkbox"
            simple.contains("Switch", ignoreCase = true) -> "switch"
            simple.contains("Radio", ignoreCase = true) -> "radio"
            simple.contains("TextView", ignoreCase = true) -> "text"
            simple.contains("Image", ignoreCase = true) -> "image"
            simple.contains("RecyclerView", ignoreCase = true) ||
                simple.contains("ScrollView", ignoreCase = true) ||
                simple.contains("ListView", ignoreCase = true) -> "list"
            simple.contains("WebView", ignoreCase = true) -> "webview"
            simple.isNotEmpty() -> simple.lowercase()
            else -> "view"
        }
    }

    private fun formatNodeLine(node: AccessibleNodeSnapshot): String {
        val flags = buildList {
            if (node.clickable) add("click")
            if (node.editable) add("edit")
            if (node.scrollable) add("scroll")
            if (node.isPassword) add("password")
            if (node.focused) add("focused")
        }.joinToString(",")
        val parts = buildList {
            add("#${node.index}[${node.role}]")
            if (node.text.isNotEmpty()) add("text=\"${node.text}\"")
            if (node.contentDescription.isNotEmpty()) add("desc=\"${node.contentDescription}\"")
            if (node.viewId.isNotEmpty()) add("id=${node.viewId}")
            if (flags.isNotEmpty()) add("($flags)")
        }
        return parts.joinToString(" ")
    }
}
