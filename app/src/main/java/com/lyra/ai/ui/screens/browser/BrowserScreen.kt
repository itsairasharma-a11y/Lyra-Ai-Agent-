package com.lyra.ai.ui.screens.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.browser.BrowserController
import com.lyra.ai.ui.components.LyraLoadChip
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.ShimmerLoadingBar
import com.lyra.ai.ui.theme.LyraThemeTokens
import org.json.JSONTokener

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    onOpenMenu: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    val browserState by BrowserController.state.collectAsStateWithLifecycle()
    val pendingUrl by BrowserController.pendingUrl.collectAsStateWithLifecycle()

    var addressInput by remember(browserState.currentUrl) { mutableStateOf(browserState.currentUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) wv.goBack() else onBack()
    }

    LaunchedEffect(pendingUrl) {
        val target = BrowserController.consumePendingUrl()
        if (target != null) {
            addressInput = target
            webViewRef?.loadUrl(target)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LyraTopBar(
            title = "Browser",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                Row {
                    IconButton(onClick = { webViewRef?.goBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back page", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { webViewRef?.goForward() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward page", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload page", tint = palette.accentEnd, modifier = Modifier.size(20.dp))
                    }
                }
            }
        )

        // Address bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.cardSurface)
                .border(1.dp, palette.outline.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (addressInput.isEmpty()) {
                    Text("URL ya search likho...", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                BasicTextField(
                    value = addressInput,
                    onValueChange = { addressInput = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accentEnd),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            val url = BrowserController.requestOpenUrl(addressInput)
                            BrowserController.consumePendingUrl()
                            webViewRef?.loadUrl(url)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("browser_address_input")
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(visible = browserState.isLoading) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
            ) {
                ShimmerLoadingBar(height = 3.dp)
                LyraLoadChip(
                    label = "Page load ho raha hai",
                    accentStart = palette.accentStart,
                    accentEnd = palette.cyanGlow,
                    compact = true,
                    testTag = "browser_loading_chip"
                )
            }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.saveFormData = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val scheme = request?.url?.scheme?.lowercase().orEmpty()
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            BrowserController.updateMeta(url.orEmpty(), view?.title.orEmpty(), true)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            BrowserController.updateMeta(url.orEmpty(), view?.title.orEmpty(), false)
                            // Extract visible text only (no auto-login or form filling)
                            view?.evaluateJavascript("(function(){return document.body ? document.body.innerText.slice(0,12000) : '';})()") { raw ->
                                val decoded = runCatching {
                                    JSONTokener(raw).nextValue()?.toString().orEmpty()
                                }.getOrDefault("")
                                BrowserController.updateExtractedText(decoded)
                            }
                        }
                    }
                    loadUrl(browserState.currentUrl)
                    webViewRef = this
                }
            }
        )
    }
}
