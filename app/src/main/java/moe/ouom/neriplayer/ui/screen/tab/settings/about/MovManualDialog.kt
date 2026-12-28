package moe.ouom.neriplayer.ui.screen.tab.settings.about

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewAssetLoader

private const val MANUAL_ROOT = "https://appassets.androidplatform.net/manual/"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MovManualDialog(start: String = "guide", close: () -> Unit) {
    val reader = remember { mutableStateOf<WebView?>(null) }
    val back = {
        val view = reader.value
        if (view != null && view.canGoBack()) view.goBack() else close()
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                TopAppBar(
                    title = { Text("Mov. 帮助") },
                    navigationIcon = {
                        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                    },
                    actions = { IconButton(onClick = close) { Icon(Icons.Outlined.Close, "关闭") } }
                )
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        val assets = WebViewAssetLoader.AssetsPathHandler(context)
                        val loader = WebViewAssetLoader.Builder()
                            .addPathHandler("/manual/") { path ->
                                if (path.matches(Regex("[a-z]+[.](html|css|webp)"))) assets.handle(path) else null
                            }.build()
                        WebView(context).apply {
                            reader.value = this
                            settings.apply {
                                blockNetworkLoads = true
                                allowFileAccess = false
                                allowContentAccess = false
                                builtInZoomControls = true
                                displayZoomControls = false
                                useWideViewPort = true
                                loadWithOverviewMode = true
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                                    loader.shouldInterceptRequest(request.url)

                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (request.url.toString().startsWith(MANUAL_ROOT)) return false
                                    if (request.isForMainFrame && request.hasGesture() && request.url.scheme == "https") {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                    }
                                    return true
                                }
                            }
                            loadUrl("$MANUAL_ROOT$start.html")
                        }
                    },
                    onRelease = { reader.value = null; it.destroy() }
                )
            }
        }
    }
}
