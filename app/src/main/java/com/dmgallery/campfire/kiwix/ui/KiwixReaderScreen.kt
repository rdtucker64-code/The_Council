package com.dmgallery.campfire

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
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
    val webViewRef = remember { arrayOfNulls<WebView>(1) }
    var canGoBack by remember { mutableStateOf(false) }

    LaunchedEffect(initialUrl) {
        webViewRef[0]?.loadUrl(initialUrl)
    }

    // Handle system back button
    BackHandler(enabled = true) {
        val webView = webViewRef[0]
        if (canGoBack && webView?.canGoBack() == true) {
            webView.goBack()
        } else {
            onNavigateHome()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiwix ZIM Reader", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        val webView = webViewRef[0]
                        if (canGoBack && webView?.canGoBack() == true) {
                            webView.goBack()
                        } else {
                            onNavigateHome()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        webViewRef[0]?.loadUrl("https://campfire.zim/main")
                    }) {
                        Icon(Icons.Default.Home, contentDescription = "Library Index")
                    }
                    IconButton(onClick = {
                        webViewRef[0]?.reload()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload")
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
                        webViewRef[0] = this
                        setBackgroundColor(android.graphics.Color.parseColor("#121212"))

                        settings.apply {
                            javaScriptEnabled = true
                            builtInZoomControls = true
                            displayZoomControls = false
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            allowFileAccess = true
                            databaseEnabled = true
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

                                    try {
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
                                        android.util.Log.e("KiwixReader", "Error intercepting asset '$rawPath': ${t.message}", t)
                                        val errorHtml = """
                                            <!DOCTYPE html>
                                            <html>
                                            <head>
                                              <meta charset="UTF-8">
                                              <meta name="viewport" content="width=device-width, initial-scale=1.0">
                                              <title>Load Error</title>
                                              <style>
                                                body { font-family: system-ui, sans-serif; padding: 24px; color: #e0e0e0; background: #121212; }
                                                h1 { color: #f44336; }
                                                p { line-height: 1.5; color: #ccc; }
                                                a { color: #64b5f6; font-weight: bold; text-decoration: none; }
                                              </style>
                                            </head>
                                            <body>
                                              <h1>Error Loading Content</h1>
                                              <p>Failed to resolve '<strong>$rawPath</strong>':</p>
                                              <p style="color: #ef5350;">${t.javaClass.simpleName}: ${t.message}</p>
                                              <p><a href="https://campfire.zim/main">← Back to Kiwix Library</a></p>
                                            </body>
                                            </html>
                                        """.trimIndent()
                                        return WebResourceResponse(
                                            "text/html",
                                            "UTF-8",
                                            ByteArrayInputStream(errorHtml.toByteArray(Charsets.UTF_8))
                                        )
                                    }

                                    // Fallback for not found resources
                                    val fallbackHtml = """
                                        <!DOCTYPE html>
                                        <html>
                                        <head>
                                          <meta charset="UTF-8">
                                          <meta name="viewport" content="width=device-width, initial-scale=1.0">
                                          <title>Article Not Found</title>
                                          <style>
                                            body { font-family: system-ui, sans-serif; padding: 24px; color: #e0e0e0; background: #121212; }
                                            h1 { color: #ff9800; }
                                            p { font-size: 16px; line-height: 1.5; color: #bbb; }
                                            a { color: #64b5f6; text-decoration: none; font-weight: bold; }
                                          </style>
                                        </head>
                                        <body>
                                          <h1>Article Not Found</h1>
                                          <p>The requested path '<strong>$rawPath</strong>' could not be found in your installed Kiwix ZIM archives.</p>
                                          <p><a href="https://campfire.zim/main">← Back to Kiwix Library</a></p>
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
                                canGoBack = view?.canGoBack() == true
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                canGoBack = view?.canGoBack() == true
                            }
                        }

                        loadUrl(initialUrl)
                    }
                },
                update = { view ->
                    webViewRef[0] = view
                },
                onRelease = { view ->
                    try {
                        view.stopLoading()
                        view.loadUrl("about:blank")
                        view.clearHistory()
                        view.removeAllViews()
                        view.destroy()
                    } catch (_: Throwable) {}
                    webViewRef[0] = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
