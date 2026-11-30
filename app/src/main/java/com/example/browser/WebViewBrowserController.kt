package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.example.settings.SafeLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONObject

@Serializable
private data class JsInspectPayload(
    val url: String = "",
    val title: String = "",
    val visibleText: String = "",
    val inputs: List<WebInputInfo> = emptyList(),
    val links: List<WebLinkInfo> = emptyList(),
    val loginHeuristic: Boolean = false,
    val captchaDetected: Boolean = false,
    val truncated: Boolean = false
)

@Serializable
private data class JsUnsavedPayload(
    val hasUnsavedFormInput: Boolean = false,
    val hasFocusedTextField: Boolean = false,
    val reasons: List<String> = emptyList()
)

@Serializable
private data class JsActionPayload(
    val ok: Boolean = false,
    val message: String = "",
    val matches: List<WebElementMatch> = emptyList()
)

class WebViewBrowserController(
    context: Context,
    private val logger: SafeLogger,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : BrowserController {

    private val appContext = context.applicationContext
    private val mutableContext = MutableContextWrapper(appContext)
    private val mutex = Mutex()

    private val _liveState = MutableStateFlow(BrowserLiveState())
    override val liveState: StateFlow<BrowserLiveState> = _liveState.asStateFlow()

    private var webView: WebView? = null
    private var pageLoadDeferred: CompletableDeferred<Boolean>? = null
    private var pendingUploadCallback: ValueCallback<Array<Uri>>? = null

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebViewOnMain(): WebView {
        val existing = webView
        if (existing != null && !_liveState.value.renderProcessCrashed) {
            return existing
        }
        if (existing != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            runCatching { existing.destroy() }
            webView = null
        }

        val created = WebView(mutableContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadsImagesAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
            }

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    _liveState.value = _liveState.value.copy(
                        currentUrl = url ?: _liveState.value.currentUrl,
                        isTabOpen = true,
                        isLoading = true,
                        pageLoaded = false,
                        lastError = null,
                        renderProcessCrashed = false,
                        userClosed = false
                    )
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    CookieManager.getInstance().flush()
                    _liveState.value = _liveState.value.copy(
                        currentUrl = url ?: view?.url ?: _liveState.value.currentUrl,
                        currentTitle = view?.title.orEmpty(),
                        isTabOpen = true,
                        isLoading = false,
                        pageLoaded = true
                    )
                    pageLoadDeferred?.complete(true)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            error?.description?.toString() ?: "Page load error"
                        } else {
                            "Page load error"
                        }
                        _liveState.value = _liveState.value.copy(
                            isLoading = false,
                            pageLoaded = false,
                            lastError = desc
                        )
                        pageLoadDeferred?.complete(false)
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    if (request?.isForMainFrame == true) {
                        val code = errorResponse?.statusCode
                        _liveState.value = _liveState.value.copy(
                            lastHttpStatusCode = code,
                            lastError = if (code != null && code >= 400) "HTTP $code" else _liveState.value.lastError
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    logger.e(TAG, "WebView render process gone (didCrash=${detail?.didCrash()})")
                    _liveState.value = _liveState.value.copy(
                        pageLoaded = false,
                        isLoading = false,
                        renderProcessCrashed = true,
                        lastError = "WebView render process crashed"
                    )
                    pageLoadDeferred?.complete(false)
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    _liveState.value = _liveState.value.copy(currentTitle = title.orEmpty())
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    pendingUploadCallback?.onReceiveValue(null)
                    pendingUploadCallback = filePathCallback
                    _liveState.value = _liveState.value.copy(
                        activeUploads = _liveState.value.activeUploads + 1
                    )
                    return false
                }
            }

            setDownloadListener { _, _, _, _, _ ->
                _liveState.value = _liveState.value.copy(
                    activeDownloads = _liveState.value.activeDownloads + 1
                )
            }
        }
        webView = created
        return created
    }

    override suspend fun openUrl(url: String): BrowserActionResult = mutex.withLock {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return BrowserActionResult(
                success = false,
                failureReason = "Only http:// and https:// URLs are supported.",
                observed = "Rejected URL: $trimmed"
            )
        }

        val deferred = CompletableDeferred<Boolean>()
        pageLoadDeferred = deferred

        withContext(Dispatchers.Main) {
            val view = ensureWebViewOnMain()
            _liveState.value = _liveState.value.copy(
                isTabOpen = true,
                userClosed = false,
                renderProcessCrashed = false,
                lastError = null,
                lastHttpStatusCode = null
            )
            view.loadUrl(trimmed)
        }

        val finished = withTimeoutOrNull(12_000L) { deferred.await() } ?: false
        delay(200L)
        val snap = runInspectInternal(2000)
        val state = _liveState.value
        return if (finished && !state.renderProcessCrashed) {
            BrowserActionResult(
                success = true,
                observed = "Loaded URL: ${state.currentUrl} (title: '${state.currentTitle}')",
                snapshot = snap,
                requiresUserManualAction = snap?.captchaDetected == true || snap?.loginRequiredHeuristic == true
            )
        } else {
            BrowserActionResult(
                success = state.lastError == null && !state.renderProcessCrashed,
                failureReason = state.lastError ?: if (!finished) "Timed out waiting for page load." else null,
                observed = "Page status for $trimmed: loaded=${state.pageLoaded}, error=${state.lastError}",
                snapshot = snap
            )
        }
    }

    override suspend fun inspectPage(maxTextChars: Int): BrowserActionResult = mutex.withLock {
        val state = _liveState.value
        if (!state.isTabOpen || webView == null) {
            return BrowserActionResult(
                success = false,
                failureReason = "No browser tab is open. Call open_browser_tab or navigate_browser first.",
                observed = "Browser tab is not open."
            )
        }
        if (state.renderProcessCrashed) {
            return BrowserActionResult(
                success = false,
                failureReason = "WebView render process crashed.",
                observed = "Page crashed; reload or reopen URL."
            )
        }
        val snapshot = runInspectInternal(maxTextChars.coerceIn(400, 4000))
            ?: return BrowserActionResult(
                success = false,
                failureReason = "Failed to inspect WebView DOM.",
                observed = "Could not inspect page."
            )

        val notice = buildString {
            append("Title: ${snapshot.title} | URL: ${snapshot.url}")
            if (snapshot.captchaDetected) {
                append(" | CAPTCHA DETECTED (pause and ask user; do NOT attempt bypass)")
            }
            if (snapshot.loginRequiredHeuristic) {
                append(" | LOGIN REQUIRED DETECTED (pause and ask user; do NOT bypass)")
            }
        }
        return BrowserActionResult(
            success = true,
            observed = notice,
            snapshot = snapshot,
            requiresUserManualAction = snapshot.captchaDetected || snapshot.loginRequiredHeuristic
        )
    }

    override suspend fun findElement(query: String?, selector: String?): BrowserActionResult = mutex.withLock {
        val qJs = JSONObject.quote(query.orEmpty())
        val selJs = JSONObject.quote(selector.orEmpty())
        val script = """
            (function() {
              var q = ($qJs).toLowerCase();
              var sel = $selJs;
              var results = [];
              var candidates = [];
              if (sel) {
                try { candidates = Array.prototype.slice.call(document.querySelectorAll(sel)); } catch(e) { return JSON.stringify({ok:false, message:'Invalid CSS selector: '+e.message, matches:[]}); }
              } else {
                candidates = Array.prototype.slice.call(document.querySelectorAll('a,button,input,select,textarea,[role="button"],[contenteditable="true"]'));
              }
              for (var i = 0; i < candidates.length && results.length < 15; i++) {
                var el = candidates[i];
                var style = window.getComputedStyle(el);
                if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
                var txt = (el.innerText || el.value || el.placeholder || el.getAttribute('aria-label') || '').trim();
                var id = el.id || '';
                var name = el.name || '';
                var type = (el.type || '').toLowerCase();
                var hay = (txt + ' ' + id + ' ' + name).toLowerCase();
                if (!q || hay.indexOf(q) !== -1 || sel) {
                  var tag = el.tagName.toLowerCase();
                  var derivedSel = id ? ('#' + id) : (name ? (tag + '[name="' + name.replace(/"/g, '\\"') + '"]') : tag);
                  results.push({
                    selector: derivedSel,
                    tag: tag,
                    type: type,
                    text: type === 'password' ? '[REDACTED PASSWORD]' : txt.substring(0, 80),
                    id: id,
                    name: name,
                    isPassword: type === 'password',
                    clickable: (tag === 'a' || tag === 'button' || el.getAttribute('role') === 'button' || type === 'submit' || type === 'button')
                  });
                }
              }
              return JSON.stringify({ok: results.length > 0, message: results.length > 0 ? ('Found ' + results.length + ' element(s)') : 'No matching elements found', matches: results});
            })();
        """.trimIndent()

        val payload = evalJson<JsActionPayload>(script)
            ?: return BrowserActionResult(false, "JS evaluation failed", "Failed to find element")
        val summary = if (payload.matches.isEmpty()) {
            payload.message
        } else {
            payload.matches.joinToString("\n") { m ->
                "${m.selector} [${m.tag}/${m.type}] text=\"${m.text}\""
            }
        }
        return BrowserActionResult(
            success = payload.ok,
            failureReason = if (!payload.ok) payload.message else null,
            observed = summary,
            matches = payload.matches
        )
    }

    override suspend fun fillInput(
        value: String,
        selector: String?,
        query: String?,
        submit: Boolean
    ): BrowserActionResult = mutex.withLock {
        val selJs = JSONObject.quote(selector.orEmpty())
        val qJs = JSONObject.quote(query.orEmpty())
        val valJs = JSONObject.quote(value)
        val submitFlag = if (submit) "true" else "false"
        val script = """
            (function() {
              var sel = $selJs;
              var q = ($qJs).toLowerCase();
              var val = $valJs;
              var target = null;
              if (sel) {
                try { target = document.querySelector(sel); } catch(e) { return JSON.stringify({ok:false, message:'Invalid selector: '+e.message, matches:[]}); }
              }
              if (!target && q) {
                var inputs = document.querySelectorAll('input,textarea,[contenteditable="true"]');
                for (var i = 0; i < inputs.length; i++) {
                  var el = inputs[i];
                  var hay = ((el.id||'') + ' ' + (el.name||'') + ' ' + (el.placeholder||'') + ' ' + (el.getAttribute('aria-label')||'')).toLowerCase();
                  if (hay.indexOf(q) !== -1) { target = el; break; }
                }
              }
              if (!target) return JSON.stringify({ok:false, message:'Input element not found.', matches:[]});
              var type = (target.type || '').toLowerCase();
              if (target.isContentEditable) {
                target.focus();
                target.innerText = val;
              } else {
                target.focus();
                target.value = val;
              }
              target.setAttribute('data-nemo-dirty', 'true');
              target.dispatchEvent(new Event('input', {bubbles:true}));
              target.dispatchEvent(new Event('change', {bubbles:true}));
              if ($submitFlag && target.form) {
                if (typeof target.form.requestSubmit === 'function') target.form.requestSubmit();
                else target.form.submit();
              }
              var shown = (type === 'password') ? '[REDACTED PASSWORD]' : val.substring(0, 60);
              return JSON.stringify({ok:true, message:'Filled ' + target.tagName.toLowerCase() + ' (' + (target.id || target.name || 'input') + ') with ' + shown, matches:[]});
            })();
        """.trimIndent()

        val payload = evalJson<JsActionPayload>(script)
            ?: return BrowserActionResult(false, "JS evaluation failed", "Failed to fill input")
        return BrowserActionResult(
            success = payload.ok,
            failureReason = if (!payload.ok) payload.message else null,
            observed = payload.message
        )
    }

    override suspend fun selectOption(
        optionValueOrText: String,
        selector: String?,
        query: String?
    ): BrowserActionResult = mutex.withLock {
        val selJs = JSONObject.quote(selector.orEmpty())
        val qJs = JSONObject.quote(query.orEmpty())
        val optJs = JSONObject.quote(optionValueOrText)
        val script = """
            (function() {
              var sel = $selJs;
              var q = ($qJs).toLowerCase();
              var optTarget = ($optJs).toLowerCase();
              var target = sel ? document.querySelector(sel) : null;
              if (!target) {
                var selects = document.querySelectorAll('select');
                for (var i = 0; i < selects.length; i++) {
                  var s = selects[i];
                  var hay = ((s.id||'') + ' ' + (s.name||'') + ' ' + (s.getAttribute('aria-label')||'')).toLowerCase();
                  if (!q || hay.indexOf(q) !== -1) { target = s; break; }
                }
              }
              if (!target || target.tagName.toLowerCase() !== 'select') {
                return JSON.stringify({ok:false, message:'No matching <select> element found.', matches:[]});
              }
              for (var j = 0; j < target.options.length; j++) {
                var o = target.options[j];
                if ((o.value||'').toLowerCase() === optTarget || (o.text||'').trim().toLowerCase() === optTarget || (o.text||'').toLowerCase().indexOf(optTarget) !== -1) {
                  target.selectedIndex = j;
                  target.setAttribute('data-nemo-dirty', 'true');
                  target.dispatchEvent(new Event('change', {bubbles:true}));
                  return JSON.stringify({ok:true, message:'Selected option "' + o.text + '" on ' + (target.id || target.name || 'select'), matches:[]});
                }
              }
              return JSON.stringify({ok:false, message:'Option "' + $optJs + '" not found in <select>.', matches:[]});
            })();
        """.trimIndent()

        val payload = evalJson<JsActionPayload>(script)
            ?: return BrowserActionResult(false, "JS evaluation failed", "Failed to select option")
        return BrowserActionResult(
            success = payload.ok,
            failureReason = if (!payload.ok) payload.message else null,
            observed = payload.message
        )
    }

    override suspend fun click(selector: String?, query: String?): BrowserActionResult = mutex.withLock {
        val selJs = JSONObject.quote(selector.orEmpty())
        val qJs = JSONObject.quote(query.orEmpty())
        val script = """
            (function() {
              var sel = $selJs;
              var q = ($qJs).toLowerCase();
              var target = sel ? document.querySelector(sel) : null;
              if (!target && q) {
                var els = document.querySelectorAll('a,button,input[type="submit"],input[type="button"],[role="button"]');
                for (var i = 0; i < els.length; i++) {
                  var el = els[i];
                  var txt = (el.innerText || el.value || el.getAttribute('aria-label') || '').trim().toLowerCase();
                  if (txt.indexOf(q) !== -1) { target = el; break; }
                }
              }
              if (!target) return JSON.stringify({ok:false, message:'Clickable element not found.', matches:[]});
              target.click();
              return JSON.stringify({ok:true, message:'Clicked web element: ' + (target.innerText || target.value || target.id || target.tagName), matches:[]});
            })();
        """.trimIndent()
        val payload = evalJson<JsActionPayload>(script)
            ?: return BrowserActionResult(false, "JS evaluation failed", "Failed to click element")
        return BrowserActionResult(
            success = payload.ok,
            failureReason = if (!payload.ok) payload.message else null,
            observed = payload.message
        )
    }

    override suspend fun scroll(direction: String, pixels: Int): BrowserActionResult = mutex.withLock {
        val dy = when (direction.lowercase()) {
            "up" -> -pixels.coerceIn(100, 2000)
            else -> pixels.coerceIn(100, 2000)
        }
        val res = evalRaw("(function(){ window.scrollBy(0, $dy); return 'scrolled'; })();")
        return if (res != null) {
            BrowserActionResult(true, observed = "Scrolled page by $dy px vertically.")
        } else {
            BrowserActionResult(false, "Failed to scroll page.", "Could not scroll page.")
        }
    }

    override suspend fun evaluateInPage(script: String): BrowserActionResult = mutex.withLock {
        val out = evalRaw(script)
        return if (out != null) {
            BrowserActionResult(true, observed = out.take(1500))
        } else {
            BrowserActionResult(false, "JavaScript evaluation returned null.", "JS evaluation failed.")
        }
    }

    override suspend fun checkUnsavedWork(): UnsavedWorkReport = mutex.withLock {
        val state = _liveState.value
        val reasons = mutableListOf<String>()
        val hasTransfer = state.activeUploads > 0 || state.activeDownloads > 0
        if (state.activeUploads > 0) reasons.add("Active file upload in progress")
        if (state.activeDownloads > 0) reasons.add("Active file download in progress")

        val jsReport = if (webView != null && state.isTabOpen && !state.renderProcessCrashed) {
            val script = """
                (function() {
                  var dirty = false;
                  var focused = false;
                  var reasons = [];
                  var active = document.activeElement;
                  if (active) {
                    var tag = active.tagName ? active.tagName.toLowerCase() : '';
                    var type = (active.type || '').toLowerCase();
                    if ((tag === 'textarea' || active.isContentEditable || (tag === 'input' && ['hidden','submit','button','checkbox','radio'].indexOf(type) === -1))) {
                      focused = true;
                      reasons.push('A text input field is currently focused');
                    }
                  }
                  var fields = document.querySelectorAll('input,textarea,select,[contenteditable="true"]');
                  for (var i = 0; i < fields.length; i++) {
                    var f = fields[i];
                    var ft = (f.type || '').toLowerCase();
                    if (ft === 'hidden' || ft === 'submit' || ft === 'button') continue;
                    var isDirtyAttr = f.getAttribute('data-nemo-dirty') === 'true';
                    var valChanged = f.tagName.toLowerCase() === 'select'
                      ? false
                      : (f.isContentEditable ? (f.innerText || '').trim().length > 0 : (f.value || '').length > 0 && f.value !== (f.defaultValue || ''));
                    if (isDirtyAttr || valChanged) {
                      dirty = true;
                      reasons.push('Unsaved form input detected');
                      break;
                    }
                  }
                  return JSON.stringify({hasUnsavedFormInput: dirty, hasFocusedTextField: focused, reasons: reasons});
                })();
            """.trimIndent()
            evalJson<JsUnsavedPayload>(script)
        } else {
            null
        }

        if (jsReport != null) {
            reasons.addAll(jsReport.reasons)
        }
        return UnsavedWorkReport(
            hasUnsavedFormInput = jsReport?.hasUnsavedFormInput ?: false,
            hasActiveUploadOrDownload = hasTransfer,
            hasFocusedTextField = jsReport?.hasFocusedTextField ?: false,
            details = reasons.distinct()
        )
    }

    override suspend fun pingPageResponsive(timeoutMs: Long): Boolean {
        val state = _liveState.value
        if (webView == null || !state.isTabOpen || state.renderProcessCrashed) return false
        val result = withTimeoutOrNull(timeoutMs) {
            evalRaw("'nemo_pong'")
        }
        return result?.contains("nemo_pong") == true
    }

    override suspend fun detectLoginRequiredHeuristic(): Boolean {
        val state = _liveState.value
        if (state.lastHttpStatusCode == 401 || state.lastHttpStatusCode == 403) return true
        val lowerUrl = state.currentUrl.lowercase()
        if (lowerUrl.contains("/login") || lowerUrl.contains("/signin") || lowerUrl.contains("accounts.google")) {
            return true
        }
        if (webView == null || !state.isTabOpen || state.renderProcessCrashed) return false
        val snap = mutex.withLock { runInspectInternal(800) }
        return snap?.loginRequiredHeuristic == true
    }

    override suspend fun reloadIfSafe(force: Boolean): BrowserActionResult {
        if (!force) {
            val unsaved = checkUnsavedWork()
            if (unsaved.hasUnsavedWork) {
                return BrowserActionResult(
                    success = false,
                    failureReason = "UNSAVED_WORK_BLOCKED: ${unsaved.details.joinToString("; ")}",
                    observed = "Reload blocked to protect unsaved work: ${unsaved.details.joinToString("; ")}",
                    requiresUserManualAction = true
                )
            }
        }
        val state = _liveState.value
        val url = state.currentUrl
        return withContext(Dispatchers.Main) {
            val view = webView
            if (view == null && url.isNotBlank()) {
                return@withContext openUrl(url)
            }
            if (view == null) {
                return@withContext BrowserActionResult(false, "No active WebView page to reload.", "No page loaded.")
            }
            _liveState.value = _liveState.value.copy(renderProcessCrashed = false, lastError = null)
            view.reload()
            BrowserActionResult(true, observed = "Reloaded $url")
        }
    }

    override suspend fun closeTabByUser() {
        withContext(Dispatchers.Main) {
            webView?.stopLoading()
            _liveState.value = _liveState.value.copy(
                isTabOpen = false,
                pageLoaded = false,
                userClosed = true,
                activeUploads = 0,
                activeDownloads = 0
            )
        }
    }

    override suspend fun clearBrowserData() {
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
            }
            runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
            runCatching {
                webView?.apply {
                    stopLoading()
                    clearCache(true)
                    clearHistory()
                    clearFormData()
                    loadUrl("about:blank")
                }
            }
            _liveState.value = BrowserLiveState()
            logger.i(TAG, "Cleared WebView cookies, WebStorage, cache, and history.")
        }
    }

    override fun attachToContainer(container: ViewGroup) {
        val view = ensureWebViewOnMain()
        mutableContext.baseContext = container.context
        (view.parent as? ViewGroup)?.let { oldParent ->
            if (oldParent != container) oldParent.removeView(view)
        }
        if (view.parent != container) {
            container.addView(view)
        }
    }

    override fun detachFromContainer(container: ViewGroup) {
        val view = webView ?: return
        if (view.parent == container) {
            container.removeView(view)
            mutableContext.baseContext = appContext
        }
    }

    private suspend fun runInspectInternal(maxTextChars: Int): WebPageSnapshot? {
        val script = """
            (function() {
              var title = document.title || '';
              var url = window.location.href || '';
              var rawText = (document.body ? (document.body.innerText || '') : '').replace(/\s+/g, ' ').trim();
              var truncated = rawText.length > $maxTextChars;
              var visibleText = rawText.substring(0, $maxTextChars);

              var inputs = [];
              var elList = document.querySelectorAll('input,textarea,select');
              for (var i = 0; i < elList.length && inputs.length < 25; i++) {
                var el = elList[i];
                var t = (el.type || '').toLowerCase();
                if (t === 'hidden') continue;
                var isPwd = (t === 'password');
                var opts = [];
                if (el.tagName.toLowerCase() === 'select') {
                  for (var j = 0; j < el.options.length && j < 12; j++) {
                    opts.push((el.options[j].text || el.options[j].value || '').substring(0, 40));
                  }
                }
                var valPreview = isPwd ? '[REDACTED PASSWORD]' : (el.value || '').substring(0, 40);
                inputs.push({
                  index: inputs.length,
                  tag: el.tagName.toLowerCase(),
                  type: t,
                  id: el.id || '',
                  name: el.name || '',
                  label: (el.getAttribute('aria-label') || '').substring(0, 50),
                  placeholder: (el.placeholder || '').substring(0, 50),
                  valuePreview: valPreview,
                  isPassword: isPwd,
                  isDirty: el.getAttribute('data-nemo-dirty') === 'true' || (!isPwd && (el.value || '') !== (el.defaultValue || '')),
                  options: opts
                });
              }

              var links = [];
              var aList = document.querySelectorAll('a[href]');
              for (var k = 0; k < aList.length && links.length < 20; k++) {
                var a = aList[k];
                var ltxt = (a.innerText || a.getAttribute('aria-label') || '').trim().substring(0, 60);
                if (ltxt) links.push({text: ltxt, href: (a.href || '').substring(0, 150)});
              }

              var lowerAll = (title + ' ' + url + ' ' + visibleText).toLowerCase();
              var hasPwd = false;
              for (var p = 0; p < inputs.length; p++) { if (inputs[p].isPassword) { hasPwd = true; break; } }
              var loginHeuristic = hasPwd || lowerAll.indexOf('sign in') !== -1 || lowerAll.indexOf('log in') !== -1 || url.toLowerCase().indexOf('/login') !== -1;
              var captchaDetected = lowerAll.indexOf('captcha') !== -1 || lowerAll.indexOf('verify you are human') !== -1 || !!document.querySelector('iframe[src*="recaptcha"],iframe[src*="hcaptcha"],iframe[src*="turnstile"]');

              return JSON.stringify({
                url: url,
                title: title,
                visibleText: visibleText,
                inputs: inputs,
                links: links,
                loginHeuristic: loginHeuristic,
                captchaDetected: captchaDetected,
                truncated: truncated
              });
            })();
        """.trimIndent()

        val payload = evalJson<JsInspectPayload>(script) ?: return null
        return WebPageSnapshot(
            url = payload.url.ifBlank { _liveState.value.currentUrl },
            title = payload.title.ifBlank { _liveState.value.currentTitle },
            visibleTextSummary = payload.visibleText,
            inputs = payload.inputs,
            links = payload.links,
            loginRequiredHeuristic = payload.loginHeuristic,
            captchaDetected = payload.captchaDetected,
            truncated = payload.truncated
        )
    }

    private suspend inline fun <reified T> evalJson(script: String): T? {
        val raw = evalRaw(script) ?: return null
        return runCatching { json.decodeFromString<T>(raw) }.getOrNull()
    }

    private suspend fun evalRaw(script: String): String? {
        return withContext(Dispatchers.Main) {
            val view = webView ?: return@withContext null
            val deferred = CompletableDeferred<String?>()
            view.evaluateJavascript(script) { value ->
                deferred.complete(decodeEvaluateJsResult(value))
            }
            withTimeoutOrNull(4_000L) { deferred.await() }
        }
    }

    private fun decodeEvaluateJsResult(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        if (raw.startsWith("\"") && raw.endsWith("\"")) {
            return runCatching {
                json.decodeFromString<String>(raw)
            }.getOrElse {
                raw.removeSurrounding("\"")
            }
        }
        return raw
    }

    companion object {
        private const val TAG = "WebViewBrowserController"
    }
}
