package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NemoAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _serviceConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        _lastEventTimestampMs.value = System.currentTimeMillis()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        _serviceConnected.value = false
        instanceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _serviceConnected.value = false
        instanceRef = null
        super.onDestroy()
    }

    fun currentRootNode(): AccessibilityNodeInfo? = rootInActiveWindow

    companion object {
        private var instanceRef: WeakReference<NemoAccessibilityService>? = null
        private val _serviceConnected = MutableStateFlow(false)
        val serviceConnected: StateFlow<Boolean> = _serviceConnected.asStateFlow()

        private val _lastEventTimestampMs = MutableStateFlow(0L)
        val lastEventTimestampMs: StateFlow<Long> = _lastEventTimestampMs.asStateFlow()

        fun currentService(): NemoAccessibilityService? = instanceRef?.get()

        fun isEnabledInSystem(context: Context): Boolean {
            if (_serviceConnected.value && currentService() != null) return true
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val expected = ComponentName(context, NemoAccessibilityService::class.java)
            val enabledSetting = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledSetting)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expected) return true
            }
            return am?.isEnabled == true && _serviceConnected.value
        }
    }
}

class AndroidAccessibilityController(
    private val context: Context,
    private val allowedPackagesProvider: () -> Set<String> = { emptySet() }
) : AccessibilityController {

    private val _isServiceEnabled = MutableStateFlow(NemoAccessibilityService.isEnabledInSystem(context))
    override val isServiceEnabled: StateFlow<Boolean> = _isServiceEnabled.asStateFlow()

    override fun refreshEnabledState(): Boolean {
        val enabled = NemoAccessibilityService.isEnabledInSystem(context)
        _isServiceEnabled.value = enabled
        return enabled
    }

    override fun openAccessibilitySettings(): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override suspend fun inspectCurrentScreen(): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val root = service.currentRootNode()
        val pkg = root?.packageName?.toString().orEmpty()
        checkPackageAllowlist(pkg)?.let { return it }
        val snapshot = UiTreeSanitizer.buildCompactSnapshot(
            root = root?.let { AndroidUiNodeAdapter(it) },
            packageName = pkg
        )
        return if (!snapshot.accessible) {
            AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = snapshot.summaryText,
                snapshot = snapshot
            )
        } else {
            AccessibilityOpResult(
                success = true,
                accessible = true,
                observed = snapshot.summaryText,
                snapshot = snapshot
            )
        }
    }

    override suspend fun findElements(
        query: String?,
        viewId: String?,
        role: String?
    ): AccessibilityOpResult {
        val inspected = inspectCurrentScreen()
        if (!inspected.success || inspected.snapshot == null) return inspected

        val matches = inspected.snapshot.nodes.filter { node ->
            matchesCriteria(node, query, viewId, role)
        }
        return if (matches.isEmpty()) {
            AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "No visible accessible element matched criteria (query='$query', viewId='$viewId', role='$role').",
                observed = inspected.snapshot.summaryText,
                snapshot = inspected.snapshot
            )
        } else {
            val summary = matches.joinToString("\n") { n ->
                "#${n.index}[${n.role}] text=\"${n.text}\" desc=\"${n.contentDescription}\" id=${n.viewId}"
            }
            AccessibilityOpResult(
                success = true,
                accessible = true,
                observed = "Matched ${matches.size} element(s):\n$summary",
                snapshot = inspected.snapshot
            )
        }
    }

    override suspend fun clickElement(
        query: String?,
        viewId: String?,
        role: String?,
        index: Int?
    ): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val root = service.currentRootNode()
            ?: return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes no accessible root node."
            )
        checkPackageAllowlist(root.packageName?.toString().orEmpty())?.let { return it }

        val nodes = collectVisibleNodes(root)
        if (nodes.isEmpty()) {
            return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes 0 accessible nodes."
            )
        }

        val target = findTargetNode(nodes, query, viewId, role, index)
            ?: return AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "Target element not found on current screen.",
                observed = UiTreeSanitizer.buildCompactSnapshot(AndroidUiNodeAdapter(root), root.packageName?.toString().orEmpty()).summaryText
            )

        val clickableTarget = findClickableAncestor(target) ?: target
        val clicked = clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val label = describeNodeSafe(target)
        return if (clicked) {
            AccessibilityOpResult(
                success = true,
                accessible = true,
                observed = "Clicked element: $label",
                matchedTargetLabel = label
            )
        } else {
            AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "ACTION_CLICK was rejected by target node ($label).",
                observed = "Failed to click $label",
                matchedTargetLabel = label
            )
        }
    }

    override suspend fun enterText(
        text: String,
        query: String?,
        viewId: String?,
        index: Int?
    ): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val root = service.currentRootNode()
            ?: return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes no accessible root node."
            )
        checkPackageAllowlist(root.packageName?.toString().orEmpty())?.let { return it }

        val nodes = collectVisibleNodes(root)
        if (nodes.isEmpty()) {
            return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes 0 accessible nodes."
            )
        }

        val target = findTargetNode(nodes, query, viewId, role = "input", index = index)
            ?: nodes.firstOrNull { it.isEditable && it.isFocused }
            ?: nodes.firstOrNull { it.isEditable }
            ?: return AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "No editable input node matched on current screen.",
                observed = UiTreeSanitizer.buildCompactSnapshot(AndroidUiNodeAdapter(root), root.packageName?.toString().orEmpty()).summaryText
            )

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val bundle = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
        val targetAdapter = AndroidUiNodeAdapter(target)
        val isPwd = UiTreeSanitizer.isPasswordNode(targetAdapter)
        val displayedValue = if (isPwd) UiTreeSanitizer.MASKED_PASSWORD else "\"${text.take(60)}\""
        val targetLabel = describeNodeSafe(target)
        return if (setOk) {
            AccessibilityOpResult(
                success = true,
                accessible = true,
                observed = "Entered text $displayedValue into $targetLabel",
                matchedTargetLabel = targetLabel
            )
        } else {
            AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "ACTION_SET_TEXT rejected by $targetLabel.",
                observed = "Failed to enter text into $targetLabel",
                matchedTargetLabel = targetLabel
            )
        }
    }

    override suspend fun scrollScreen(direction: ScrollDirection): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val root = service.currentRootNode()
            ?: return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes no accessible root node."
            )
        checkPackageAllowlist(root.packageName?.toString().orEmpty())?.let { return it }

        val nodes = collectVisibleNodes(root)
        if (nodes.isEmpty()) {
            return AccessibilityOpResult(
                success = false,
                accessible = false,
                failureReason = "not accessible",
                observed = "not accessible: active window exposes 0 accessible nodes."
            )
        }

        val scrollable = nodes.firstOrNull { it.isScrollable } ?: root
        val action = when (direction) {
            ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val ok = scrollable.performAction(action)
        return if (ok) {
            AccessibilityOpResult(
                success = true,
                accessible = true,
                observed = "Scrolled ${direction.name.lowercase()} on ${scrollable.className ?: "screen"}."
            )
        } else {
            AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "Scroll ${direction.name.lowercase()} did not move (no scrollable container or end reached).",
                observed = "Could not scroll ${direction.name.lowercase()}."
            )
        }
    }

    override suspend fun pressBack(): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) {
            AccessibilityOpResult(success = true, accessible = true, observed = "Performed global Back navigation.")
        } else {
            AccessibilityOpResult(
                success = false,
                accessible = true,
                failureReason = "GLOBAL_ACTION_BACK failed.",
                observed = "Failed to perform Back action."
            )
        }
    }

    override suspend fun waitForCondition(
        text: String?,
        viewId: String?,
        timeoutMs: Long
    ): AccessibilityOpResult {
        val service = requireService() ?: return serviceDisabledResult()
        val clampedTimeout = timeoutMs.coerceIn(250L, 30_000L)
        val deadline = System.currentTimeMillis() + clampedTimeout
        val initialEventTs = NemoAccessibilityService.lastEventTimestampMs.value

        while (System.currentTimeMillis() <= deadline) {
            val root = service.currentRootNode()
            if (root != null) {
                val pkg = root.packageName?.toString().orEmpty()
                checkPackageAllowlist(pkg)?.let { return it }
                val snapshot = UiTreeSanitizer.buildCompactSnapshot(
                    root = AndroidUiNodeAdapter(root),
                    packageName = pkg
                )
                if (!snapshot.accessible) {
                    return AccessibilityOpResult(
                        success = false,
                        accessible = false,
                        failureReason = "not accessible",
                        observed = snapshot.summaryText,
                        snapshot = snapshot
                    )
                }
                if (!text.isNullOrBlank() || !viewId.isNullOrBlank()) {
                    val matched = snapshot.nodes.any { node -> matchesCriteria(node, text, viewId, null) }
                    if (matched) {
                        return AccessibilityOpResult(
                            success = true,
                            accessible = true,
                            observed = "Condition matched on screen.\n${snapshot.summaryText}",
                            snapshot = snapshot
                        )
                    }
                } else if (NemoAccessibilityService.lastEventTimestampMs.value > initialEventTs) {
                    return AccessibilityOpResult(
                        success = true,
                        accessible = true,
                        observed = "Screen change detected.\n${snapshot.summaryText}",
                        snapshot = snapshot
                    )
                }
            }
            delay(250L)
        }

        val finalInspect = inspectCurrentScreen()
        return AccessibilityOpResult(
            success = false,
            accessible = finalInspect.accessible,
            failureReason = "Timed out after ${clampedTimeout}ms waiting for condition (text='$text', viewId='$viewId').",
            observed = finalInspect.observed,
            snapshot = finalInspect.snapshot
        )
    }

    private fun requireService(): NemoAccessibilityService? {
        val enabled = refreshEnabledState()
        return if (enabled) NemoAccessibilityService.currentService() else null
    }

    private fun serviceDisabledResult(): AccessibilityOpResult {
        return AccessibilityOpResult(
            success = false,
            accessible = false,
            failureReason = "NEMO AI Accessibility Service is disabled. Ask the user to enable it in Accessibility Settings.",
            observed = "Accessibility Service is currently disabled."
        )
    }

    private fun checkPackageAllowlist(packageName: String): AccessibilityOpResult? {
        if (packageName.isBlank() || packageName == context.packageName) return null
        val allowlist = allowedPackagesProvider()
        if (allowlist.isEmpty()) return null
        if (allowlist.contains(packageName)) return null
        return AccessibilityOpResult(
            success = false,
            accessible = false,
            failureReason = "ACCESSIBILITY_ALLOWLIST_BLOCKED: '$packageName' is not in NEMO AI Accessibility Allowlist.",
            observed = "Blocked accessibility access for '$packageName'. Enable it in Settings > Accessibility Allowlist."
        )
    }

    private fun collectVisibleNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo) {
            if (result.size >= 200 || !node.isVisibleToUser) return
            result.add(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { walk(it) }
            }
        }
        walk(root)
        return result
    }

    private fun findTargetNode(
        nodes: List<AccessibilityNodeInfo>,
        query: String?,
        viewId: String?,
        role: String?,
        index: Int?
    ): AccessibilityNodeInfo? {
        if (index != null) {
            val snapshot = UiTreeSanitizer.buildCompactSnapshot(
                root = nodes.firstOrNull()?.let { AndroidUiNodeAdapter(it) },
                packageName = nodes.firstOrNull()?.packageName?.toString().orEmpty()
            )
            val snapNode = snapshot.nodes.firstOrNull { it.index == index }
            if (snapNode != null) {
                val bySnap = nodes.firstOrNull { node ->
                    val adapter = AndroidUiNodeAdapter(node)
                    val vid = adapter.viewIdResourceName?.substringAfterLast('/').orEmpty()
                    val t = if (UiTreeSanitizer.isPasswordNode(adapter)) UiTreeSanitizer.MASKED_PASSWORD else adapter.text?.trim().orEmpty()
                    (snapNode.viewId.isNotEmpty() && vid == snapNode.viewId) ||
                        (snapNode.text.isNotEmpty() && t == snapNode.text) ||
                        (snapNode.contentDescription.isNotEmpty() && adapter.contentDescription?.toString()?.trim() == snapNode.contentDescription)
                }
                if (bySnap != null) return bySnap
            }
        }

        return nodes.firstOrNull { node ->
            val adapter = AndroidUiNodeAdapter(node)
            val nodeRole = UiTreeSanitizer.deriveRole(adapter.className)
            val nodeVid = adapter.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val nodeText = if (UiTreeSanitizer.isPasswordNode(adapter)) "" else adapter.text?.trim().orEmpty()
            val nodeDesc = if (UiTreeSanitizer.isPasswordNode(adapter)) "" else adapter.contentDescription?.trim().orEmpty()
            val nodeHint = adapter.hintText?.trim().orEmpty()

            val vidMatch = viewId.isNullOrBlank() || nodeVid.equals(viewId.trim(), ignoreCase = true) ||
                adapter.viewIdResourceName.orEmpty().contains(viewId.trim(), ignoreCase = true)
            val roleMatch = role.isNullOrBlank() || nodeRole.equals(role.trim(), ignoreCase = true)
            val queryMatch = query.isNullOrBlank() ||
                nodeText.contains(query.trim(), ignoreCase = true) ||
                nodeDesc.contains(query.trim(), ignoreCase = true) ||
                nodeHint.contains(query.trim(), ignoreCase = true)

            vidMatch && roleMatch && queryMatch &&
                (!query.isNullOrBlank() || !viewId.isNullOrBlank() || !role.isNullOrBlank())
        }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun describeNodeSafe(node: AccessibilityNodeInfo): String {
        val adapter = AndroidUiNodeAdapter(node)
        val isPwd = UiTreeSanitizer.isPasswordNode(adapter)
        val label = when {
            isPwd -> UiTreeSanitizer.MASKED_PASSWORD
            !adapter.text.isNullOrBlank() -> adapter.text!!.trim().take(40)
            !adapter.contentDescription.isNullOrBlank() -> adapter.contentDescription!!.trim().take(40)
            !adapter.hintText.isNullOrBlank() -> adapter.hintText!!.trim().take(40)
            !adapter.viewIdResourceName.isNullOrBlank() -> adapter.viewIdResourceName!!.substringAfterLast('/')
            else -> UiTreeSanitizer.deriveRole(adapter.className)
        }
        return "${UiTreeSanitizer.deriveRole(adapter.className)}('$label')"
    }

    private fun matchesCriteria(
        node: AccessibleNodeSnapshot,
        query: String?,
        viewId: String?,
        role: String?
    ): Boolean {
        val qOk = query.isNullOrBlank() ||
            (!node.isPassword && node.text.contains(query, ignoreCase = true)) ||
            node.contentDescription.contains(query, ignoreCase = true)
        val idOk = viewId.isNullOrBlank() || node.viewId.contains(viewId, ignoreCase = true)
        val roleOk = role.isNullOrBlank() || node.role.equals(role, ignoreCase = true)
        return qOk && idOk && roleOk
    }
}
