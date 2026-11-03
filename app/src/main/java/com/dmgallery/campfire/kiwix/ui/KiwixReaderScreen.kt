package com.dmgallery.campfire

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KiwixReaderScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    initialUrl: String = "https://campfire.zim/main"
) {
    val context = LocalContext.current
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var canGoBackState by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiwix Library", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (webViewInstance?.canGoBack() == true) {
                            webViewInstance?.goBack()
                        } else {
                            onNavigateHome()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            allowFileAccess = true
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val urlStr = request?.url?.toString().orEmpty()
                                if (urlStr.startsWith("https://campfire.zim") || urlStr.startsWith("http://campfire.zim")) {
                                    return false
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                val uri = request?.url ?: return null
                                val host = uri.host.orEmpty()
                                if (host.equals("campfire.zim", ignoreCase = true)) {
                                    val rawPath = uri.path.orEmpty()

                                    if (
                                        rawPath == "" ||
                                        rawPath == "/" ||
                                        rawPath.equals("/main", ignoreCase = true) ||
                                        rawPath.equals("/index.html", ignoreCase = true)
                                    ) {
                                        val libIndex = ZimArchiveManager.generateLibraryIndexHtml(context)
                                        return WebResourceResponse(
                                            libIndex.mimeType,
                                            "UTF-8",
                                            ByteArrayInputStream(libIndex.bytes)
                                        )
                                    }

                                    var caughtErrorMsg: String? = null
                                    try {
                                        val assetResult = ZimArchiveManager.getAssetByPath(context, rawPath)
                                        if (assetResult != null) {
                                            val encoding = if (assetResult.mimeType.startsWith("text/")) "UTF-8" else null
                                            return WebResourceResponse(
                                                assetResult.mimeType,
                                                encoding,
                                                ByteArrayInputStream(assetResult.bytes)
                                            )
                                        }
                                    } catch (t: Throwable) {
                                        android.util.Log.e("KiwixReader", "Error loading asset '$rawPath': ${t.message}", t)
                                        caughtErrorMsg = "${t.javaClass.simpleName}: ${t.message}"
                                    }

                                    val errorDetail = if (caughtErrorMsg != null) {
                                        "<p style=\"color: red;\"><strong>Error:</strong> $caughtErrorMsg</p>"
                                    } else ""

                                    val fallbackHtml = """
                                        <!DOCTYPE html>
                                        <html>
                                        <head>
                                          <meta charset="UTF-8">
                                          <meta name="viewport" content="width=device-width, initial-scale=1.0">
                                          <title>Article Not Found</title>
                                          <style>
                                            body { font-family: sans-serif; padding: 24px; color: #333; background: #fafafa; }
                                            h1 { color: #d32f2f; margin-bottom: 12px; }
                                            p { font-size: 16px; line-height: 1.5; color: #555; }
                                            a { color: #1976d2; text-decoration: none; font-weight: bold; }
                                          </style>
                                        </head>
                                        <body>
                                          <h1>Article Not Found</h1>
                                          <p>The requested path '<strong>$rawPath</strong>' could not be found in your installed Kiwix ZIM archives.</p>
                                          $errorDetail
                                          <p><a href="https://campfire.zim/main">← Back to Kiwix Library</a></p>
                                          <p>Please download a ZIM reference archive in the Kiwix Downloader.</p>
                                        </body>
                                        </html>
                                    """.trimIndent()

                                    return WebResourceResponse(
                                        "text/html",
                                        "UTF-8",
                                        ByteArrayInputStream(fallbackHtml.toByteArray(Charsets.UTF_8))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                canGoBackState = view?.canGoBack() == true
                            }
                        }

                        loadUrl(initialUrl)
                        webViewInstance = this
                    }
                },
                update = { view ->
                    webViewInstance = view
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
