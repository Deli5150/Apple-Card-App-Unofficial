package dev.cardwallet.applecard.ui

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import org.json.JSONObject

const val CARD_ORIGIN = "https://card.apple.com"

/** Hosts the embedded browser may navigate to; anything else opens in the system browser. */
private fun allowedHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "apple.com" || h.endsWith(".apple.com") || h.endsWith(".cdn-apple.com") || h.endsWith(".icloud.com") || h.endsWith(".apple")
}

/**
 * Signed-in card.apple.com session. You sign in on Apple's own page (password and two-factor
 * code go straight to Apple); while you browse, the page's account data is mirrored into the app.
 * Payments, autopay, statements and savings transfers are completed here, on Apple's site.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSessionScreen(vm: AppViewModel, s: Screen.Web) {
    val ctx = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Connecting to card.apple.com…") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    val script = remember { ctx.assets.open("capture.js").bufferedReader().use { it.readText() } }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            CookieManager.getInstance().flush()
        }
    }

    Column(Modifier.fillMaxSize().background(Wallet.Bg).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") {
                val w = webView
                if (w != null && canGoBack) w.goBack() else vm.back()
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(s.title, style = Wallet.Headline)
                Text(status, style = Wallet.Caption, maxLines = 1)
            }
            CircleButton(Icons.Default.Refresh, "Reload") { webView?.reload() }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(androidx.compose.ui.graphics.Color.White)
                .clickable { vm.back() }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                Text("Done", color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
        if (!s.hint.isNullOrBlank()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                .background(Wallet.Blue.copy(alpha = 0.18f)).padding(10.dp)) {
                Text(s.hint, color = Wallet.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth().height(2.dp), color = Wallet.Blue, trackColor = Wallet.Bg)

        AndroidView(
            modifier = Modifier.fillMaxSize().imePadding(),
            factory = { c ->
                if (dev.cardwallet.applecard.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                WebView(c).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.setSupportMultipleWindows(false)
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    // Present as regular Chrome for Android. Pretending to be an iPhone makes Apple's sign-in
                    // attempt iOS-only steps, and the "; wv" WebView marker can trigger "unsupported browser" paths.
                    settings.userAgentString = android.webkit.WebSettings.getDefaultUserAgent(c)
                        .replace("; wv)", ")").replace(Regex("""\s*Version/\d+(\.\d+)*"""), "")
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    val listenerOk = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                    if (listenerOk) {
                        WebViewCompat.addWebMessageListener(this, "AppleCardBridge", setOf(CARD_ORIGIN)) { _, message, origin, isMainFrame, _ ->
                            if (origin.toString().trimEnd('/') != CARD_ORIGIN || !isMainFrame) return@addWebMessageListener
                            val o = runCatching { JSONObject(message.data ?: return@addWebMessageListener) }.getOrNull() ?: return@addWebMessageListener
                            when (o.optString("kind")) {
                                "json" -> { vm.ingest(o.optString("url"), o.optString("body")); captured++ }
                                "sync-start" -> status = "Signed in · Syncing your account…"
                                "sync-progress" -> status = "Syncing · ${o.optString("step")}"
                                "csv-sync" -> vm.importCsv(o.optString("body"), fullHistory = o.optBoolean("complete"))
                                "csv" -> { vm.importCsv(o.optString("body")); status = "Imported exported transactions" }
                                "sync-done" -> {
                                    val partial = o.optInt("exportFailures") > 0 || (o.optJSONArray("errors")?.length() ?: 0) > 0
                                    status = if (partial) "Synced, with some gaps" else "Synced"
                                    if (s.autoClose) {
                                        vm.say(if (partial) "Synced. Some data couldn't be downloaded; try Sync again later." else "Your Apple Card is up to date")
                                        vm.finishWebSession()
                                    }
                                }
                                "ready" -> if (captured == 0) status = "Sign in to sync your account"
                                "signin-opened", "signin-shown" -> if (captured == 0) status = "Sign in with your Apple Account"
                            }
                        }
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && listenerOk) {
                        WebViewCompat.addDocumentStartJavaScript(this, script, setOf(CARD_ORIGIN))
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            if (uri.scheme == "https" && allowedHost(uri.host)) return false
                            runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            return true
                        }
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { canGoBack = view.canGoBack() }
                        override fun onPageFinished(view: WebView, url: String?) {
                            canGoBack = view.canGoBack()
                            // Fallback for old WebViews without document-start scripts.
                            if (listenerOk && !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
                                url?.startsWith(CARD_ORIGIN) == true) view.evaluateJavascript(script, null)
                        }
                    }
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
                        override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                            if (dev.cardwallet.applecard.BuildConfig.DEBUG) android.util.Log.d("CardWeb", "${m.messageLevel()} ${m.sourceId()}:${m.lineNumber()} ${m.message()}")
                            return true
                        }
                    }
                    // Statement PDFs and other non-blob downloads go through the system download manager.
                    setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                        if (url.startsWith("blob:") || url.startsWith("data:")) return@setDownloadListener
                        download(c, url, userAgent, contentDisposition, mimeType)
                    }
                    if (!listenerOk) status = "This device's WebView is too old to sync; you can still use the site."
                    loadUrl(CARD_ORIGIN + s.path)
                    webView = this
                }
            },
        )
    }
}

private fun download(c: Context, url: String, ua: String, cd: String?, mime: String?) {
    runCatching {
        val name = URLUtil.guessFileName(url, cd, mime)
        val req = DownloadManager.Request(Uri.parse(url))
            .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
            .addRequestHeader("User-Agent", ua)
            .setMimeType(mime)
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
    }
}

/** Sign out of card.apple.com inside the app by clearing its cookies and web storage. */
fun signOutWeb(onDone: () -> Unit) {
    android.webkit.WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush(); onDone() }
}
