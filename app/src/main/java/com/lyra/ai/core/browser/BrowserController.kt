package com.lyra.ai.core.browser

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class BrowserState(
    val currentUrl: String = "https://www.google.com",
    val pageTitle: String = "",
    val pageText: String = "",
    val isLoading: Boolean = false
)

/**
 * Shared state bridge between the in-app WebView BrowserScreen and Browser tools
 * (open_url, read_page). Emits openBrowserEvents so tools actually navigate to BrowserScreen.
 */
object BrowserController {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()

    private val _openBrowserEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openBrowserEvents: SharedFlow<String> = _openBrowserEvents.asSharedFlow()

    fun requestOpenUrl(rawUrl: String): String {
        val clean = rawUrl.trim()
        val normalized = when {
            clean.startsWith("http://", ignoreCase = true) ||
                clean.startsWith("https://", ignoreCase = true) -> clean
            clean.contains(".") && !clean.contains(" ") -> "https://$clean"
            else -> "https://www.google.com/search?q=${android.net.Uri.encode(clean)}"
        }
        _pendingUrl.value = normalized
        _state.update { it.copy(currentUrl = normalized) }
        _openBrowserEvents.tryEmit(normalized)
        return normalized
    }

    fun consumePendingUrl(): String? {
        val u = _pendingUrl.value
        _pendingUrl.value = null
        return u
    }

    fun updateMeta(url: String, title: String, isLoading: Boolean) {
        _state.update {
            it.copy(
                currentUrl = url.ifBlank { it.currentUrl },
                pageTitle = title,
                isLoading = isLoading
            )
        }
    }

    fun updateExtractedText(text: String) {
        _state.update { it.copy(pageText = text.take(12_000)) }
    }
}
