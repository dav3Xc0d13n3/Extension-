package com.example.accessibility

import android.text.InputType
import android.view.ViewGroup
import com.example.browser.BrowserActionResult
import com.example.browser.BrowserController
import com.example.browser.BrowserLiveState
import com.example.browser.UnsavedWorkReport
import com.example.tools.ToolRegistry
import com.example.tools.UrlLauncher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage2AccessibilityEngineTest {

    private class FakeUiNode(
        override val className: String? = "android.widget.TextView",
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val hintText: String? = null,
        override val viewIdResourceName: String? = null,
        override val isVisibleToUser: Boolean = true,
        override val isClickable: Boolean = false,
        override val isEditable: Boolean = false,
        override val isScrollable: Boolean = false,
        override val isPassword: Boolean = false,
        override val isFocused: Boolean = false,
        override val inputType: Int = InputType.TYPE_CLASS_TEXT,
        override val boundsString: String = "[0,0,100,40]",
        private val children: List<FakeUiNode> = emptyList()
    ) : UiNodeAdapter {
        override val childCount: Int get() = children.size
        override fun childAt(index: Int): UiNodeAdapter? = children.getOrNull(index)
    }

    @Test
    fun `empty or null hierarchy returns clear not accessible snapshot`() {
        val nullSnap = UiTreeSanitizer.buildCompactSnapshot(null, "com.secure.bank")
        assertFalse(nullSnap.accessible)
        assertTrue(nullSnap.summaryText.contains("not accessible", ignoreCase = true))

        val hiddenRoot = FakeUiNode(
            className = "android.widget.FrameLayout",
            isVisibleToUser = false,
            children = listOf(FakeUiNode(text = "Invisible"))
        )
        val emptySnap = UiTreeSanitizer.buildCompactSnapshot(hiddenRoot, "com.game.surface")
        assertFalse(emptySnap.accessible)
        assertTrue(emptySnap.summaryText.contains("not accessible", ignoreCase = true))
        assertEquals(0, emptySnap.nodes.size)
    }

    @Test
    fun `password fields are masked and secrets are never included in snapshot`() {
        val secretPassword = "SuperSecretPassword!99"
        val root = FakeUiNode(
            className = "android.widget.LinearLayout",
            children = listOf(
                FakeUiNode(
                    className = "android.widget.EditText",
                    text = "alice@example.com",
                    viewIdResourceName = "com.app:id/email_input",
                    isEditable = true
                ),
                FakeUiNode(
                    className = "android.widget.EditText",
                    text = secretPassword,
                    contentDescription = secretPassword,
                    viewIdResourceName = "com.app:id/password_input",
                    isEditable = true,
                    isPassword = true
                ),
                FakeUiNode(
                    className = "android.widget.EditText",
                    text = "987654",
                    viewIdResourceName = "com.app:id/pin_input",
                    isEditable = true,
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                )
            )
        )

        val snap = UiTreeSanitizer.buildCompactSnapshot(root, "com.app")
        assertTrue(snap.accessible)
        assertEquals(2, snap.maskedPasswordCount)
        assertFalse(snap.summaryText.contains(secretPassword))
        assertFalse(snap.summaryText.contains("987654"))
        assertTrue(snap.summaryText.contains(UiTreeSanitizer.MASKED_PASSWORD))
        assertTrue(snap.summaryText.contains("alice@example.com"))
    }

    @Test
    fun `snapshot caps nodes and output size strictly`() {
        val manyButtons = (1..80).map { i ->
            FakeUiNode(
                className = "android.widget.Button",
                text = "Action Button Number $i with extra descriptive padding text",
                isClickable = true
            )
        }
        val root = FakeUiNode(className = "android.widget.LinearLayout", children = manyButtons)
        val snap = UiTreeSanitizer.buildCompactSnapshot(root, "com.app", maxNodes = 12, maxChars = 900)
        assertTrue(snap.accessible)
        assertTrue(snap.truncated)
        assertTrue(snap.nodes.size <= 12)
        assertTrue(snap.summaryText.length <= 960)
    }

    @Test
    fun `full Stage 2 registry exposes exact 20 implemented tools`() {
        val dummyA11y = object : AccessibilityController {
            override val isServiceEnabled: StateFlow<Boolean> = MutableStateFlow(false)
            override fun refreshEnabledState() = false
            override fun openAccessibilitySettings() = true
            override suspend fun inspectCurrentScreen() = AccessibilityOpResult(false, "disabled", "disabled", accessible = false)
            override suspend fun findElements(query: String?, viewId: String?, role: String?) = inspectCurrentScreen()
            override suspend fun clickElement(query: String?, viewId: String?, role: String?, index: Int?) = inspectCurrentScreen()
            override suspend fun enterText(text: String, query: String?, viewId: String?, index: Int?) = inspectCurrentScreen()
            override suspend fun scrollScreen(direction: ScrollDirection) = inspectCurrentScreen()
            override suspend fun pressBack() = inspectCurrentScreen()
            override suspend fun waitForCondition(text: String?, viewId: String?, timeoutMs: Long) = inspectCurrentScreen()
        }
        val dummyBrowser = object : BrowserController {
            override val liveState: StateFlow<BrowserLiveState> = MutableStateFlow(BrowserLiveState())
            override suspend fun openUrl(url: String) = BrowserActionResult(false, observed = "")
            override suspend fun inspectPage(maxTextChars: Int) = BrowserActionResult(false, observed = "")
            override suspend fun findElement(query: String?, selector: String?) = BrowserActionResult(false, observed = "")
            override suspend fun fillInput(value: String, selector: String?, query: String?, submit: Boolean) = BrowserActionResult(false, observed = "")
            override suspend fun selectOption(optionValueOrText: String, selector: String?, query: String?) = BrowserActionResult(false, observed = "")
            override suspend fun click(selector: String?, query: String?) = BrowserActionResult(false, observed = "")
            override suspend fun scroll(direction: String, pixels: Int) = BrowserActionResult(false, observed = "")
            override suspend fun evaluateInPage(script: String) = BrowserActionResult(false, observed = "")
            override suspend fun checkUnsavedWork() = UnsavedWorkReport()
            override suspend fun pingPageResponsive(timeoutMs: Long) = false
            override suspend fun detectLoginRequiredHeuristic() = false
            override suspend fun reloadIfSafe(force: Boolean) = BrowserActionResult(false, observed = "")
            override suspend fun closeTabByUser() {}
            override fun attachToContainer(container: ViewGroup) {}
            override fun detachFromContainer(container: ViewGroup) {}
        }

        val registry = ToolRegistry.createFullRegistry(
            urlLauncher = UrlLauncher { true },
            accessibilityController = dummyA11y,
            appLauncher = AppLauncher { AppLaunchResult(true, message = "ok") },
            browserController = dummyBrowser
        )

        val expected = setOf(
            "open_url", "wait", "save_checkpoint", "notify_user", "request_confirmation", "finish_task",
            "inspect_current_screen", "inspect_accessible_elements", "click_element", "enter_text",
            "scroll_screen", "press_back", "launch_application", "wait_for_condition",
            "open_browser_tab", "navigate_browser", "inspect_webpage", "find_web_element",
            "fill_web_input", "select_web_option"
        )
        assertEquals(expected, registry.allTools().map { it.name }.toSet())
    }
}
