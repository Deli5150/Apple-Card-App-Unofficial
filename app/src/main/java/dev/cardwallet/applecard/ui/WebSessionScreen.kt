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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.BuildConfig
import dev.cardwallet.applecard.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

const val CARD_ORIGIN = "https://card.apple.com"

/** Hosts the embedded browser may navigate to; anything else opens in the system browser. */
private fun allowedHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "apple.com" || h.endsWith(".apple.com") || h.endsWith(".cdn-apple.com") || h.endsWith(".icloud.com") || h.endsWith(".apple")
}

/** What the page script tells the UI. */
sealed interface WebEvent {
    data object SignInShown : WebEvent
    data object SyncStarted : WebEvent
    /** Apple accepted the sign-in and the page can read your account. */
    data object SignedIn : WebEvent
    data class Progress(val step: String, val pct: Float = -1f) : WebEvent
    data class Done(val partial: Boolean) : WebEvent
    /** Amount filled in and Apple's "Confirm and Authorize Payment" screen is open; [review] is what it says. */
    data class PayReady(val amount: String, val review: PaymentReview) : WebEvent
    data class PayFillFailed(val reason: String) : WebEvent
    /** After you approved it in the app: Apple scheduled the payment. */
    data object PayDone : WebEvent
    data class PayError(val reason: String) : WebEvent
    /** No answer from Apple in time; it may or may not have gone through. */
    data object PayUnknown : WebEvent
}

/** The contents of Apple's "Confirm and Authorize Payment" screen. */
data class PaymentReview(
    val title: String,
    val bank: String,
    val multipleBanks: Boolean,
    val rows: List<Pair<String, String>>,
    val summaryLabel: String,
    val summaryAmount: String,
    val note: String,
    val hint: String,
    val payLabel: String,
) {
    companion object {
        fun from(o: JSONObject): PaymentReview {
            val rows = o.optJSONArray("rows")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("label") to it.optString("value") } }.orEmpty()
            return PaymentReview(
                title = o.optString("title").ifBlank { "Confirm and Authorize Payment" },
                bank = o.optString("bank"),
                multipleBanks = o.optInt("banks", 1) > 1,
                rows = rows.filter { it.first.isNotBlank() },
                summaryLabel = o.optString("summaryLabel"),
                summaryAmount = o.optString("summaryAmount"),
                note = o.optString("note"),
                hint = o.optString("hint"),
                payLabel = o.optString("payLabel").ifBlank { "Pay Now" },
            )
        }
    }
}

/**
 * Builds the card.apple.com WebView used both on screen and for quiet background refreshes.
 * Data messages (account JSON, transaction export, session id, sync log) go straight to the
 * view model; UI-relevant events are passed to [onEvent].
 */
@SuppressLint("SetJavaScriptEnabled")
fun createCardWebView(
    c: Context,
    vm: AppViewModel,
    path: String,
    background: Boolean = false,
    payAmount: Double? = null,
    light: Boolean = false,
    onEvent: (WebEvent) -> Unit,
    onProgress: (Int) -> Unit = {},
    onNavigated: (WebView) -> Unit = {},
): WebView {
    if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
    val script = c.assets.open("capture.js").bufferedReader().use { it.readText() }
    // Every visit gets its own report, so it always describes the latest attempt — even one that
    // stops at Apple's sign-in page before any syncing happens.
    vm.repo.startReport(if (background) "live sync" else if (payAmount != null) "payment" else "on screen")
    var signInNoted = false
    return WebView(c).apply {
        // Must fill its space: with Compose's default WRAP_CONTENT height, Android WebView gives the page a
        // 0-px viewport (100vh = 0), and card.apple.com — which sizes itself to the viewport — renders blank.
        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.setSupportMultipleWindows(false)
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // Present as regular Chrome for Android (no "; wv" WebView marker).
        settings.userAgentString = android.webkit.WebSettings.getDefaultUserAgent(c)
            .replace("; wv)", ")").replace(Regex("""\s*Version/\d+(\.\d+)*"""), "")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        val listenerOk = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        val startScriptOk = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (listenerOk) {
            WebViewCompat.addWebMessageListener(this, "AppleCardBridge", setOf(CARD_ORIGIN)) { _, message, origin, isMainFrame, _ ->
                if (origin.toString().trimEnd('/') != CARD_ORIGIN || !isMainFrame) return@addWebMessageListener
                val o = runCatching { JSONObject(message.data ?: return@addWebMessageListener) }.getOrNull() ?: return@addWebMessageListener
                when (o.optString("kind")) {
                    "json" -> vm.ingest(o.optString("url"), o.optString("body"))
                    "session" -> o.optString("id").takeIf { it.isNotBlank() }?.let { vm.repo.webSessionId = it }
                    "log" -> vm.repo.addReport((if (o.optBoolean("ok")) "✓ " else "✗ ") + o.optString("step") +
                        o.optString("detail").takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty())
                    "signed-in" -> { vm.repo.addReport("✓ Signed in"); vm.markSynced(); onEvent(WebEvent.SignedIn) }
                    "sync-start" -> { vm.repo.addReport("✓ Signed in — syncing"); onEvent(WebEvent.SyncStarted) }
                    "sync-progress" -> onEvent(WebEvent.Progress(o.optString("step"), o.optDouble("pct", -1.0).toFloat()))
                    "csv-sync" -> vm.importSyncedCsv(o.optString("body"), o.optBoolean("complete"))
                    "csv" -> vm.importCsv(o.optString("body"))
                    "sync-done" -> {
                        val partial = o.optInt("exportFailures") > 0 || (o.optJSONArray("errors")?.length() ?: 0) > 0
                        vm.repo.addReport(if (partial) "Finished with problems" else "Finished")
                        vm.markSynced()
                        onEvent(WebEvent.Done(partial))
                    }
                    "pay-ready" -> onEvent(WebEvent.PayReady(o.optString("amount"), PaymentReview.from(o)))
                    "pay-done" -> { vm.repo.addReport("✓ Payment scheduled"); onEvent(WebEvent.PayDone) }
                    "pay-error" -> { vm.repo.addReport("✗ Payment: " + o.optString("reason")); onEvent(WebEvent.PayError(o.optString("reason"))) }
                    "pay-unknown" -> onEvent(WebEvent.PayUnknown)
                    "pay-fill-failed" -> onEvent(WebEvent.PayFillFailed(o.optString("reason")))
                    "refresh-failed" -> vm.repo.addReport("✗ Live refresh — " + o.optString("detail"))
                    "session-ended" -> { vm.repo.addReport("✗ Apple ended the session (" + o.optString("detail") + ")"); onEvent(WebEvent.SignInShown) }
                    "signin-opened", "signin-shown" -> {
                        if (!signInNoted) {
                            signInNoted = true
                            vm.repo.addReport("✗ Apple asked you to sign in" +
                                if (background) " — background refresh stopped. Tap Sign In Again on the home screen." else " — waiting for you to sign in")
                        }
                        onEvent(WebEvent.SignInShown)
                    }
                }
            }
        }
        if (startScriptOk && listenerOk) {
            // Restore the saved card.apple.com session before the site's own code runs.
            vm.repo.webSessionId?.let { id ->
                val restore = "(function(){try{if(!sessionStorage.getItem('sessionId'))sessionStorage.setItem('sessionId'," +
                    JSONObject.quote(id) + ")}catch(e){}})();"
                WebViewCompat.addDocumentStartJavaScript(this, restore, setOf(CARD_ORIGIN))
            }
            // Pages that only exist inside the site (Installments, Statements…) are reached by navigating
            // there after sign-in; the page script reads this.
            if (payAmount != null && payAmount > 0) {
                val amt = String.format(java.util.Locale.US, "%.2f", payAmount)
                WebViewCompat.addDocumentStartJavaScript(this, "window.__acPayAmount=" + JSONObject.quote(amt) + ";", setOf(CARD_ORIGIN))
            }
            if (light) WebViewCompat.addDocumentStartJavaScript(this, "window.__acLight=true;", setOf(CARD_ORIGIN))
            if (path.isNotEmpty() && path !in SERVER_ROUTES) {
                WebViewCompat.addDocumentStartJavaScript(this, "window.__acRoute=" + JSONObject.quote(path) + ";", setOf(CARD_ORIGIN))
            }
            WebViewCompat.addDocumentStartJavaScript(this, script, setOf(CARD_ORIGIN))
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "https" && allowedHost(uri.host)) return false
                runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = onNavigated(view)
            override fun onPageFinished(view: WebView, url: String?) {
                onNavigated(view)
                CookieManager.getInstance().flush()
                if (listenerOk && !startScriptOk && url?.startsWith(CARD_ORIGIN) == true) view.evaluateJavascript(script, null)
            }
        }
        webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) = onProgress(newProgress)
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (BuildConfig.DEBUG) android.util.Log.d("CardWeb", "${m.messageLevel()} ${m.sourceId()}:${m.lineNumber()} ${m.message()}")
                return true
            }
        }
        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("blob:") || url.startsWith("data:")) return@setDownloadListener
            download(c, url, userAgent, contentDisposition, mimeType)
        }
        loadUrl(CARD_ORIGIN + (if (path in SERVER_ROUTES) path else "/"))
    }
}

/** card.apple.com addresses the server serves directly; everything else is a route inside the site. */
private val SERVER_ROUTES = setOf("/savings")

/**
 * Signed-in card.apple.com session on screen. You sign in on Apple's own page (password and
 * two-factor code go straight to Apple). Sign-in/sync visits return to the app by themselves.
 */
@Composable
fun WebSessionScreen(vm: AppViewModel, s: Screen.Web) {
    var progress by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Connecting to card.apple.com…") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(s.hint) }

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
            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White)
                .clickable { vm.back() }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                Text("Done", color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
        if (!hint.isNullOrBlank()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                .background(Wallet.Blue.copy(alpha = 0.18f)).padding(10.dp)) {
                Text(hint.orEmpty(), color = Wallet.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth().height(2.dp), color = Wallet.Blue, trackColor = Wallet.Bg)

        AndroidView(
            modifier = Modifier.fillMaxSize().imePadding(),
            factory = { c ->
                createCardWebView(c, vm, s.path, payAmount = s.payAmount,
                    onEvent = { e ->
                        when (e) {
                            WebEvent.SignInShown -> status = "Sign in with your Apple Account"
                            is WebEvent.PayReady -> { status = "Review and tap Pay Now"; hint = "Check the bank, then tap Pay Now to send $${e.amount}" }
                            WebEvent.PayDone, is WebEvent.PayError, WebEvent.PayUnknown -> {}
                            is WebEvent.PayFillFailed -> { status = "Enter the amount below"; hint = "Couldn't fill it in automatically (${e.reason}). Enter $${String.format(java.util.Locale.US, "%.2f", s.payAmount ?: 0.0)} and tap Pay Now." }
                            WebEvent.SignedIn -> if (s.autoClose) {
                                // Back to the app right away; live sync loads your data in the background.
                                status = "Signed in"
                                vm.signedInFromWeb()
                                webView?.stopLoading()
                                vm.finishWebSession(0)
                            }
                            WebEvent.SyncStarted -> status = "Signed in · Syncing your account…"
                            is WebEvent.Progress -> status = "Syncing · ${e.step}"
                            is WebEvent.Done -> {
                                status = if (e.partial) "Synced, with some gaps" else "Synced"
                                if (s.autoClose) {
                                    vm.say(if (e.partial) "Synced with some gaps. See Account Details → Sync Report." else "Your Apple Card is up to date")
                                    vm.finishWebSession()
                                }
                            }
                        }
                    },
                    onProgress = { progress = it },
                    onNavigated = { canGoBack = it.canGoBack() },
                ).also { webView = it }
            },
        )
    }
}

/**
 * Live sync: an invisible card.apple.com page that stays open while the app is on screen, using the
 * saved session. It reads everything when it opens, then re-checks your account every 30 seconds
 * in place (no reload) and pulls recent transactions as soon as something changes. If Apple asks
 * you to sign in again it stops and the home screen offers a Sign In button.
 */
@Composable
fun LiveSync(vm: AppViewModel) {
    val ctx = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    val full = remember { vm.wantsFullSync() }
    val scope = rememberCoroutineScope()
    fun bump(p: Float, step: String? = null) {
        if (p > vm.syncProgress.floatValue) vm.syncProgress.floatValue = p.coerceAtMost(1f)
        if (step != null) vm.syncStep.value = step
    }
    DisposableEffect(Unit) {
        vm.syncProgress.floatValue = 0.02f; vm.syncStep.value = "Connecting"
        vm.backgroundSyncing.value = true
        onDispose {
            vm.backgroundSyncing.value = false
            webView?.let { it.stopLoading(); it.destroy() }
            CookieManager.getInstance().flush()
        }
    }
    LaunchedEffect(Unit) {
        delay(120_000) // the "Updating…" note never stays up for long
        vm.backgroundSyncing.value = false
    }
    // Every 30 seconds, and right away when asked (after a payment, for example).
    val requests = vm.refreshRequests.intValue
    LaunchedEffect(ready, requests) {
        if (!ready) return@LaunchedEffect
        while (true) {
            webView?.evaluateJavascript("window.__acRefresh && window.__acRefresh()", null)
            delay(30_000)
        }
    }
    AndroidView(
        modifier = Modifier.size(1.dp).alpha(0f),
        factory = {
            createCardWebView(ctx, vm, "", background = true, light = !full, onProgress = { bump(it / 1000f) }, onEvent = { e ->
                when (e) {
                    WebEvent.SignInShown -> { ready = false; vm.endBackgroundSync(needsSignIn = true) }
                    WebEvent.SignedIn, WebEvent.SyncStarted -> bump(0.12f, "Signed in")
                    is WebEvent.Progress -> if (e.pct >= 0) bump(e.pct, e.step)
                    is WebEvent.Done -> {
                        if (full && !e.partial) vm.markFullSync()
                        bump(1f, "Done")
                        ready = true
                        scope.launch { delay(500); vm.endBackgroundSync(needsSignIn = false) }
                    }
                    else -> {}
                }
            }).also { webView = it }
        },
    )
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

/** Sign out of card.apple.com inside the app by clearing its cookies, web storage and saved session. */
fun signOutWeb(vm: AppViewModel? = null, onDone: () -> Unit) {
    vm?.repo?.webSessionId = null
    android.webkit.WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies { CookieManager.getInstance().flush(); onDone() }
}
