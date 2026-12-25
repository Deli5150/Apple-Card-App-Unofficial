package dev.cardwallet.applecard.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.DataSource

@Composable
fun AccountScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val data by vm.repo.data.collectAsState()
    val settings by vm.repo.settings.collectAsState()
    var limitDialog by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                ?.let { vm.importCsv(it) } ?: vm.say("Couldn't open that file")
        }
    }

    WalletPage(onBack = { vm.back() }, title = "Account Details") {
        item { Text("Account Details", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            GroupCard {
                ListRow("Data Source", trailing = { Text(data.source.label, style = Wallet.Body.copy(color = Wallet.Secondary)) }, showChevron = false)
                ListRow("Last Updated", trailing = {
                    Text(data.lastSyncEpoch?.let { Fmt.relative(it) } ?: "Never", style = Wallet.Body.copy(color = Wallet.Secondary))
                }, showChevron = false)
                ListRow("Transactions", trailing = { Text("${data.transactions.size}", style = Wallet.Body.copy(color = Wallet.Secondary)) }, showChevron = false, divider = false)
            }
        }
        item { SectionHeader("Payments & Bank Accounts") }
        item {
            GroupCard {
                data.bankAccounts.forEach { b ->
                    ListRow(b.name, "Account ending in ${b.suffix}", leading = { IconBadge(Icons.Default.AccountBalance, Wallet.Blue) }, showChevron = false)
                }
                ListRow("Add Bank Account", titleColor = Wallet.Blue,
                    onClick = { vm.go(Screen.Web("/settings", "Bank Accounts", "Tap Add Another Bank Account")) })
                ListRow("Autopay", trailing = {
                    Text(if (data.summary.autoPay == true || data.scheduledPayments.any { it.frequency.recurring }) "On" else "Off",
                        style = Wallet.Body.copy(color = Wallet.Secondary))
                }, onClick = { vm.go(Screen.Web("", "Autopay", "Open Payments → Set Up Autopay")) })
                ListRow("Payments Calendar", onClick = { vm.go(Screen.Payments) })
                ListRow("Update Income", "Keeps your credit line up to date", divider = false,
                    onClick = { vm.go(Screen.Web("/settings", "Update Income", "Tap Update Income")) })
            }
        }
        item {
            GroupCard { ListRow("Support", "Call Apple Card, user guide, benefits and disclosures", divider = false, onClick = { vm.go(Screen.Support) }) }
        }
        item { SectionHeader("Connect") }
        item {
            GroupCard {
                ListRow("Sign In & Sync", "Sign in on card.apple.com. Balances, statements, savings and transactions sync automatically.",
                    titleColor = Wallet.Blue, onClick = { vm.go(Screen.Web("", "Sync")) })
                ListRow("Import Exported Transactions", "Choose the CSV from card.apple.com → Statements → Export Transactions.",
                    titleColor = Wallet.Blue, onClick = { picker.launch(arrayOf("text/*", "application/csv", "application/octet-stream", "*/*")) })
                ListRow("Credit Limit", if (data.summary.creditLimit != null && settings.creditLimitOverride == null) "From card.apple.com" else "Used to estimate available credit",
                    trailing = { Text((settings.creditLimitOverride ?: data.summary.creditLimit)?.let(Fmt::money) ?: "Set", style = Wallet.Body.copy(color = Wallet.Secondary)) },
                    divider = false, onClick = { limitDialog = true })
            }
        }
        item { SectionHeader("Appearance") }
        item {
            GroupCard {
                ListRow("Merchant Logos", "Looks up each merchant's logo by its website name. No amounts or dates are sent.",
                    showChevron = false, divider = false,
                    trailing = {
                        Switch(settings.showLogos, { vm.updateSettings(settings.copy(showLogos = it)) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Wallet.Green))
                    })
            }
        }
        item { SectionHeader("Security") }
        item {
            GroupCard {
                ListRow("Require Unlock", "Fingerprint, face or screen lock when opening the app", showChevron = false, divider = false,
                    trailing = {
                        Switch(settings.biometricLock, { vm.updateSettings(settings.copy(biometricLock = it)) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Wallet.Green))
                    })
            }
            FootnoteText("Your card data is stored only in this app's private storage and is excluded from backups. Screenshots are blocked.",
                Modifier.padding(top = 6.dp))
        }
        item { SyncReportSection(vm) }
        item { UpdateSection() }
        item { SectionHeader("Advanced") }
        item {
            GroupCard {
                ListRow("Data Inspector", "See what was received from card.apple.com", onClick = { vm.go(Screen.Inspector) })
                ListRow("Sign Out of card.apple.com", titleColor = Wallet.Red, showChevron = false,
                    onClick = { signOutWeb(vm) { vm.say("Signed out of card.apple.com") } })
                ListRow("Remove All Data From This Device", titleColor = Wallet.Red, showChevron = false, divider = false, onClick = { confirmClear = true })
            }
        }
        item {
            FootnoteText("Unofficial app. Not affiliated with or endorsed by Apple Inc. or the card's issuing bank. " +
                "Payments and account changes are always completed on card.apple.com.", Modifier.padding(top = 8.dp))
        }
        item {
            GroupCard {
                ListRow("Open card.apple.com in Browser", titleColor = Wallet.Blue, divider = false,
                    onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CARD_ORIGIN))) })
            }
        }
    }

    if (limitDialog) {
        var text by remember { mutableStateOf((settings.creditLimitOverride ?: data.summary.creditLimit)?.let { "%.0f".format(it) } ?: "") }
        AlertDialog(
            onDismissRequest = { limitDialog = false }, containerColor = Wallet.Surface2,
            title = { Text("Credit Limit", color = Wallet.Text) },
            text = {
                OutlinedTextField(text, { text = it.filter { c -> c.isDigit() || c == '.' } }, prefix = { Text("$") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            },
            confirmButton = { TextButton({ vm.updateSettings(settings.copy(creditLimitOverride = text.toDoubleOrNull())); limitDialog = false }) { Text("Save") } },
            dismissButton = { TextButton({ vm.updateSettings(settings.copy(creditLimitOverride = null)); limitDialog = false }) { Text("Clear") } },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false }, containerColor = Wallet.Surface2,
        title = { Text("Remove all data?", color = Wallet.Text) },
        text = { Text("Synced and imported transactions and any card details you saved are deleted from this device, and you're signed out of card.apple.com. Your actual account isn't affected.", color = Wallet.Secondary) },
        confirmButton = { TextButton({ confirmClear = false; signOutWeb(vm) {}; vm.clearAll() }) { Text("Remove", color = Wallet.Red) } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
    )
}

/** The last sync's step-by-step result, with a Copy button so it can be shared for troubleshooting. */
@Composable
fun SyncReportSection(vm: AppViewModel) {
    val report by vm.repo.report.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    SectionHeader("Sync Report")
    GroupCard {
        if (report.isEmpty()) {
            ListRow("No sync yet", "Sign in to card.apple.com to sync your account.", showChevron = false, divider = false)
        } else {
            val problems = report.count { it.startsWith("✗") }
            ListRow(
                if (problems == 0) "Last sync succeeded" else "$problems problem${if (problems == 1) "" else "s"} in the last sync",
                report.first(), titleColor = if (problems == 0) Wallet.Text else Wallet.Orange,
                onClick = { expanded = !expanded },
            )
            if (expanded) Column(Modifier.fillMaxWidth().padding(14.dp)) {
                report.drop(1).forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (it.startsWith("✗")) Wallet.Orange else Wallet.Text) }
            }
            ListRow("Copy Report", "Contains step results and column names only, no amounts or merchants", titleColor = Wallet.Blue, showChevron = false, divider = false,
                onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(report.joinToString("\n"))); vm.say("Sync report copied") })
        }
    }
}

@Composable
fun InspectorScreen(vm: AppViewModel) {
    val captures by vm.repo.captures.collectAsState()
    var open by remember { mutableStateOf<Int?>(null) }
    WalletPage(onBack = { vm.back() }, title = "Data Inspector") {
        item { Text("Data Inspector", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            FootnoteText("Responses received from card.apple.com during this session (kept in memory only). " +
                "\"Used\" means the app recognised account data in it. If something is missing in the app, the raw data here shows what Apple sent.")
        }
        if (captures.isEmpty()) item {
            GroupCard { Text("Nothing captured yet. Use Sign In & Sync first.", style = Wallet.Footnote, modifier = Modifier.padding(16.dp)) }
        }
        captures.forEachIndexed { i, c ->
            item {
                GroupCard {
                    ListRow(c.url.substringAfter("://").take(80), "${if (c.recognised) "Used" else "Not recognised"} · ${c.body.length} chars · ${Fmt.relative(c.epochMillis)}",
                        divider = open == i, onClick = { open = if (open == i) null else i })
                    if (open == i) Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp)) {
                        Text(pretty(c.body).take(20_000), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Wallet.Text)
                    }
                }
            }
        }
    }
}

private fun pretty(s: String): String = runCatching {
    val t = s.trim()
    if (t.startsWith("[")) org.json.JSONArray(t).toString(2) else org.json.JSONObject(t).toString(2)
}.getOrDefault(s)

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Wallet.Bg).clickable(onClick = onUnlock), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(Wallet.Surface2), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Lock, null, tint = Wallet.Text, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("AC Wallet is Locked", style = Wallet.Headline)
        Text("Tap to unlock", style = Wallet.Footnote)
    }
}
