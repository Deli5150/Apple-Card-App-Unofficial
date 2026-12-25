package dev.cardwallet.applecard.ui

import android.content.Context
import android.content.ContextWrapper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import kotlinx.coroutines.delay
import org.json.JSONObject

private sealed interface PayStep {
    data class Preparing(val text: String) : PayStep
    data object SignIn : PayStep
    data class Review(val review: PaymentReview) : PayStep
    data object Sending : PayStep
    data class Done(val review: PaymentReview?) : PayStep
    data class Failed(val reason: String, val sent: Boolean) : PayStep
    data object Unknown : PayStep
}

/**
 * Pays your card without leaving the app. card.apple.com runs out of sight: it fills in the amount
 * and opens Apple's own "Confirm and Authorize Payment" screen, whose details are shown here.
 * Apple's Pay Now is pressed only when you tap Pay Now here and confirm it's you.
 */
@Composable
fun PaymentFlowScreen(vm: AppViewModel, s: Screen.Payment) {
    val ctx = LocalContext.current
    val amountText = Fmt.money(s.amount)
    var step by remember { mutableStateOf<PayStep>(PayStep.Preparing("Connecting to Apple Card…")) }
    var showWeb by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var lastReview by remember { mutableStateOf<PaymentReview?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { it.stopLoading(); it.destroy() }
            CookieManager.getInstance().flush()
        }
    }
    // Don't spin forever if the site never gets to the confirmation screen.
    LaunchedEffect(step) {
        if (step is PayStep.Preparing) {
            delay(60_000)
            if (step is PayStep.Preparing) step = PayStep.Failed("card.apple.com didn't respond. Nothing was paid.", sent = false)
        }
    }
    BackHandler(enabled = step == PayStep.Sending) { /* wait for Apple's answer */ }
    BackHandler(enabled = showWeb && step != PayStep.SignIn) { showWeb = false }

    fun pay(review: PaymentReview) {
        val go: () -> Unit = {
            step = PayStep.Sending
            val amt = String.format(java.util.Locale.US, "%.2f", s.amount)
            webView?.evaluateJavascript("window.__acConfirmPay && window.__acConfirmPay(${JSONObject.quote(amt)})") { r ->
                if (r == null || r == "null") step = PayStep.Failed("card.apple.com wasn't ready. Nothing was paid.", sent = false)
            }
            Unit
        }
        confirmItsYou(ctx, "Pay $amountText", "To ${review.summaryLabel.ifBlank { "Apple Card" }} from ${review.bank.ifBlank { "your bank" }}", onOk = go)
    }

    val webVisible = showWeb || step == PayStep.SignIn
    Box(Modifier.fillMaxSize().background(Wallet.Bg)) {
        // The card.apple.com page. It stays full size (the site lays itself out for the screen) and
        // is only shown when Apple needs you to sign in, or when you ask to see it.
        // Never made transparent: Android stops drawing a fully transparent page, and card.apple.com's
        // panels wait for their animations, so the payment would stall. The app's screen covers it instead.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(if (step == PayStep.SignIn) "Sign In to Pay $amountText" else "card.apple.com", style = Wallet.Headline)
                    Text(if (step == PayStep.SignIn) "Your payment continues here once you're signed in" else "Apple's payment page", style = Wallet.Caption)
                }
                Box(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White)
                    .clickable { if (step == PayStep.SignIn) vm.back() else showWeb = false }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                    Text(if (step == PayStep.SignIn) "Cancel" else "Done", color = Color.Black, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxSize().imePadding(),
                factory = { c ->
                    createCardWebView(c, vm, "", payAmount = s.amount, onEvent = { e ->
                        when (e) {
                            WebEvent.SignInShown -> if (step !is PayStep.Done && step != PayStep.Sending) step = PayStep.SignIn
                            WebEvent.SignedIn -> if (step == PayStep.SignIn) step = PayStep.Preparing("Getting your payment ready…")
                            WebEvent.SyncStarted -> if (step == PayStep.SignIn || step is PayStep.Preparing) step = PayStep.Preparing("Getting your payment ready…")
                            is WebEvent.PayReady -> { lastReview = e.review; step = PayStep.Review(e.review) }
                            is WebEvent.PayFillFailed -> step = PayStep.Failed("Couldn't set up the payment: ${e.reason}. Nothing was paid.", sent = false)
                            WebEvent.PayDone -> { step = PayStep.Done(lastReview); vm.maybeBackgroundSync(force = true) }
                            is WebEvent.PayError -> step = PayStep.Failed(e.reason, sent = true)
                            WebEvent.PayUnknown -> step = PayStep.Unknown
                            // The page crashed. If Pay Now was already pressed we can't tell whether it went through.
                            WebEvent.Crashed -> step = when (step) {
                                PayStep.Sending -> PayStep.Unknown
                                is PayStep.Done, PayStep.Unknown, is PayStep.Failed -> step
                                else -> PayStep.Failed("The payment page stopped working. Nothing was paid.", sent = false)
                            }
                            else -> {}
                        }
                    }).also { webView = it }
                },
            )
        }

        if (!webVisible) {
            // Native screen on top; it also keeps taps away from the hidden page.
            Box(Modifier.fillMaxSize().background(Wallet.Bg)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}) {
                AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, contentKey = { it::class }, label = "pay") { st ->
                    when (st) {
                        is PayStep.Preparing -> Waiting(amountText, st.text, onClose = { vm.back() })
                        PayStep.SignIn -> Waiting(amountText, "Signing in…", onClose = { vm.back() })
                        is PayStep.Review -> ReviewPage(st.review, amountText, onPay = { pay(st.review) }, onClose = { vm.back() }, onShowWeb = { showWeb = true })
                        PayStep.Sending -> Waiting(amountText, "Sending payment…", onClose = null)
                        is PayStep.Done -> Outcome(
                            Icons.Default.Check, Wallet.Green, "Payment Scheduled",
                            "$amountText" + (st.review?.bank?.takeIf { it.isNotBlank() }?.let { " from $it" } ?: "") + ". It may take a moment to show in your balance.",
                            primary = "Done" to { vm.home() },
                        )
                        is PayStep.Failed -> Outcome(
                            Icons.Default.PriorityHigh, Wallet.Red, if (st.sent) "Payment Not Sent" else "Couldn't Start the Payment", st.reason,
                            primary = "Close" to { vm.back() },
                            secondary = "Open card.apple.com" to { showWeb = true },
                            tertiary = "Copy Sync Report" to { copyReport(ctx, vm) },
                        )
                        PayStep.Unknown -> Outcome(
                            Icons.Default.QuestionMark, Wallet.Orange, "Waiting on Apple",
                            "Apple hasn't confirmed the payment yet. Check your card activity before trying again so you don't pay twice.",
                            primary = "Close" to { vm.home(); vm.maybeBackgroundSync(force = true) },
                            secondary = "Open card.apple.com" to { showWeb = true },
                            tertiary = "Copy Sync Report" to { copyReport(ctx, vm) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetTop(onClose: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        if (onClose != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Wallet.Surface2).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, "Close", tint = Wallet.Text, modifier = Modifier.size(20.dp))
            }
        } else Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun Sheet(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp)
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF1A1A1C)),
    ) { content() }
}

@Composable
private fun Waiting(amountText: String, text: String, onClose: (() -> Unit)?) = Sheet {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        SheetTop(onClose)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(amountText, color = Wallet.Text, fontSize = 44.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(28.dp))
            CircularProgressIndicator(color = Wallet.Text, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(16.dp))
            Text(text, style = Wallet.Callout.copy(color = Wallet.Secondary))
            Spacer(Modifier.height(80.dp))
        }
    }
}

@Composable
private fun ReviewPage(r: PaymentReview, amountText: String, onPay: () -> Unit, onClose: () -> Unit, onShowWeb: () -> Unit) = Sheet {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            SheetTop(onClose)
            Spacer(Modifier.height(22.dp))
            Text("Confirm Payment", style = Wallet.Title2)
            Text("Check the details, then tap ${r.payLabel}.", style = Wallet.Body.copy(color = Wallet.Secondary))
            Spacer(Modifier.height(28.dp))
            Text(r.summaryAmount.ifBlank { amountText }, color = Wallet.Text, fontSize = 52.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text(r.summaryLabel.ifBlank { "Pay Apple Card" }, style = Wallet.Subhead.copy(color = Wallet.Secondary),
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            GroupCard {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Wallet.Blue), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.AccountBalance, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Pay From", style = Wallet.Footnote)
                        Text(r.bank.ifBlank { "Your bank account" }, style = Wallet.Body, maxLines = 2)
                    }
                    if (r.multipleBanks) Text("Change", color = Wallet.Blue, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onShowWeb).padding(6.dp))
                }
                r.rows.forEach { (label, value) ->
                    HorizontalDivider(color = Wallet.Separator, thickness = 0.5.dp, modifier = Modifier.padding(start = 16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(label, style = Wallet.Body, modifier = Modifier.weight(1f))
                        Text(value, style = Wallet.Body.copy(color = Wallet.Secondary), textAlign = TextAlign.End)
                    }
                }
            }
            listOf(r.note, r.hint).filter { it.isNotBlank() }.distinct().forEach {
                Spacer(Modifier.height(10.dp)); FootnoteText(it)
            }
            Spacer(Modifier.height(12.dp))
            Text("View on card.apple.com", color = Wallet.Blue, fontSize = 15.sp, modifier = Modifier.clickable(onClick = onShowWeb).padding(vertical = 6.dp))
            Spacer(Modifier.height(170.dp))
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xFF1A1A1C))
                .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryButton(if (r.payLabel.equals("Pay Now", true)) "Pay $amountText Now" else r.payLabel, Modifier.fillMaxWidth(), onClick = onPay)
            Spacer(Modifier.height(10.dp))
            Text("Cancel", color = Wallet.Blue, fontSize = 17.sp, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
        }
    }
}

@Composable
private fun Outcome(
    icon: ImageVector, tint: Color, title: String, body: String,
    primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null,
    tertiary: Pair<String, () -> Unit>? = null,
) = Sheet {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text(title, style = Wallet.Title2, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(body, style = Wallet.Callout.copy(color = Wallet.Secondary), textAlign = TextAlign.Center)
            Spacer(Modifier.height(120.dp))
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryButton(primary.first, Modifier.fillMaxWidth(), onClick = primary.second)
            if (secondary != null) {
                Spacer(Modifier.height(10.dp))
                Text(secondary.first, color = Wallet.Blue, fontSize = 17.sp, modifier = Modifier.clickable(onClick = secondary.second).padding(8.dp))
            }
            if (tertiary != null) {
                Text(tertiary.first, color = Wallet.Secondary, fontSize = 15.sp, modifier = Modifier.clickable(onClick = tertiary.second).padding(8.dp))
            }
        }
    }
}

private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Fingerprint, face or screen lock before a payment goes out. Skipped only if the phone has no lock set up. */
private fun confirmItsYou(ctx: Context, title: String, subtitle: String, onOk: () -> Unit) {
    val act = ctx.findActivity() ?: return onOk()
    val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (BiometricManager.from(act).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) return onOk()
    BiometricPrompt(act, ContextCompat.getMainExecutor(act), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
    }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(subtitle).setAllowedAuthenticators(auth).build())
}

private fun copyReport(ctx: Context, vm: AppViewModel) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("Apple Card sync report", vm.repo.report.value.joinToString("\n")))
    vm.say("Sync report copied")
}
