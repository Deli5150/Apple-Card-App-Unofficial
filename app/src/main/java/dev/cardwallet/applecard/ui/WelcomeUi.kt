package dev.cardwallet.applecard.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.flow.MutableStateFlow

/** The one-time introduction shown the first time the app opens (including after updating to 1.0). */
object Welcome {
    private const val PREFS = "welcome"
    private const val KEY_SEEN = "seen_v1"

    /** True while the introduction still needs to be shown. The update sheet waits until it's closed. */
    val showing = MutableStateFlow<Boolean?>(null)

    fun init(ctx: Context) {
        if (showing.value == null) showing.value = !ctx.getSharedPreferences(PREFS, 0).getBoolean(KEY_SEEN, false)
    }

    fun dismiss(ctx: Context) {
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_SEEN, true).apply()
        showing.value = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WelcomeSheetHost() {
    val ctx = LocalContext.current
    Welcome.init(ctx)
    val show by Welcome.showing.collectAsState()
    if (show != true) return
    // Only "Get Started" closes it, so the notice is read at least once.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden })
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = sheetState,
        containerColor = Wallet.Bg,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars).padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIconImage(Modifier.size(80.dp))
            Text("Welcome to\nApple Card for Android", color = Wallet.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center, lineHeight = 36.sp, modifier = Modifier.padding(top = 16.dp))
            Text("Your Apple Card, in a wallet-style app on your Android phone.", style = Wallet.Subhead.copy(color = Wallet.Secondary),
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))

            Column(Modifier.fillMaxWidth().padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Feature(Icons.Default.CreditCard, Wallet.Blue, "Your Card at a Glance",
                    "See your balance, available credit, statements, transactions and Savings.")
                Feature(Icons.Default.Payments, Color(0xFF30D158), "Pay in the App",
                    "Make a payment from your bank account without leaving the app.")
                Feature(Icons.Default.Sync, Color(0xFFFF9F0A), "Always Up to Date",
                    "Your account refreshes automatically while the app is open.")
                Feature(Icons.Default.Lock, Color(0xFFBF5AF2), "Private",
                    "You sign in on Apple’s own card.apple.com page. The app doesn’t store your password, and your card data stays on this phone.")
            }

            Row(Modifier.fillMaxWidth().padding(top = 26.dp).clip(RoundedCornerShape(16.dp)).background(Wallet.Surface).padding(14.dp)) {
                Icon(Icons.Default.Info, null, tint = Wallet.Secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Unofficial App", style = Wallet.Headline)
                    Text(
                        "This is an unofficial app for Android. It isn’t made, endorsed or supported by Apple Inc. or the bank that issues " +
                            "Apple Card. Apple and Apple Card are trademarks of Apple Inc. For help with your account, contact Apple Card support.",
                        style = Wallet.Footnote, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            PrimaryButton("Get Started", Modifier.fillMaxWidth().padding(top = 22.dp)) { Welcome.dismiss(ctx) }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, tint: Color, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Wallet.Headline)
            Text(body, style = Wallet.Subhead.copy(color = Wallet.Secondary), modifier = Modifier.padding(top = 2.dp))
        }
    }
    Spacer(Modifier.height(0.dp))
}
