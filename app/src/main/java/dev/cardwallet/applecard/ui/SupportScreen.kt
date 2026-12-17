package dev.cardwallet.applecard.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen

/** The links card.apple.com → Support offers, plus Benefits and Disclosures. */
private const val SUPPORT_PHONE = "1-877-255-5923"
private const val SUPPORT_SITE = "https://support.apple.com/apple-card"
private const val WEB_GUIDE = "https://support.apple.com/guide/apple-card-web-servicing/welcome"
private const val DATA_PRIVACY = "https://support.apple.com/en-us/HT210662"

@Composable
fun SupportScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    WalletPage(onBack = { vm.back() }, title = "Support") {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Support", style = Wallet.LargeTitle)
                Text("Help with your Apple Card account is available 24 hours a day.", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            }
        }
        item {
            GroupCard {
                ListRow("Call Apple Card Support", SUPPORT_PHONE, leading = { IconBadge(Icons.Default.Phone, Color(0xFF30D158)) },
                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$SUPPORT_PHONE"))) } })
                ListRow("Support Website", "support.apple.com", leading = { IconBadge(Icons.Default.Public, Wallet.Blue) }, onClick = { open(SUPPORT_SITE) })
                ListRow("Web User Guide", "Using Apple Card on the web", leading = { IconBadge(Icons.AutoMirrored.Filled.MenuBook, Color(0xFFFF9F0A)) },
                    divider = false, onClick = { open(WEB_GUIDE) })
            }
        }
        item { SectionHeader("Apple Card") }
        item {
            GroupCard {
                ListRow("Apple Card Benefits", leading = { IconBadge(Icons.Default.CardGiftcard, Color(0xFFBF5AF2)) },
                    onClick = { vm.go(Screen.Web("/settings", "Apple Card Benefits", "Tap View Apple Card Benefits")) })
                ListRow("Disclosures", leading = { IconBadge(Icons.Default.Description, Wallet.Surface3) },
                    onClick = { vm.go(Screen.Web("", "Disclosures", "Scroll to the bottom and tap See Disclosures")) })
                ListRow("How Your Data Is Managed", leading = { IconBadge(Icons.Default.Shield, Wallet.Surface3) },
                    divider = false, onClick = { open(DATA_PRIVACY) })
            }
        }
        item {
            FootnoteText("AC Wallet is an unofficial app. Apple Card Support can help with your account, but not with this app.",
                Modifier.padding(top = 6.dp))
        }
    }
}
