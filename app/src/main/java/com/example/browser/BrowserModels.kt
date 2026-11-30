package com.example.browser

import kotlinx.serialization.Serializable

@Serializable
data class WebInputInfo(
    val index: Int,
    val tag: String,
    val type: String,
    val id: String = "",
    val name: String = "",
    val label: String = "",
    val placeholder: String = "",
    val valuePreview: String = "",
    val isPassword: Boolean = false,
    val isDirty: Boolean = false,
    val options: List<String> = emptyList()
)

@Serializable
data class WebLinkInfo(
    val text: String,
    val href: String
)

@Serializable
data class WebPageSnapshot(
    val url: String,
    val title: String,
    val visibleTextSummary: String,
    val inputs: List<WebInputInfo> = emptyList(),
    val links: List<WebLinkInfo> = emptyList(),
    val loginRequiredHeuristic: Boolean = false,
    val captchaDetected: Boolean = false,
    val truncated: Boolean = false
)

@Serializable
data class WebElementMatch(
    val selector: String,
    val tag: String,
    val type: String = "",
    val text: String = "",
    val id: String = "",
    val name: String = "",
    val isPassword: Boolean = false,
    val clickable: Boolean = false
)

@Serializable
data class UnsavedWorkReport(
    val hasUnsavedFormInput: Boolean = false,
    val hasActiveUploadOrDownload: Boolean = false,
    val hasFocusedTextField: Boolean = false,
    val details: List<String> = emptyList()
) {
    val hasUnsavedWork: Boolean
        get() = hasUnsavedFormInput || hasActiveUploadOrDownload || hasFocusedTextField
}

data class BrowserLiveState(
    val currentUrl: String = "",
    val currentTitle: String = "",
    val isTabOpen: Boolean = false,
    val pageLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val lastHttpStatusCode: Int? = null,
    val lastError: String? = null,
    val renderProcessCrashed: Boolean = false,
    val userClosed: Boolean = false,
    val activeUploads: Int = 0,
    val activeDownloads: Int = 0
)

data class BrowserActionResult(
    val success: Boolean,
    val failureReason: String? = null,
    val observed: String,
    val snapshot: WebPageSnapshot? = null,
    val matches: List<WebElementMatch> = emptyList(),
    val requiresUserManualAction: Boolean = false
)
