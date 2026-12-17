package dev.cardwallet.applecard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.Analytics
import dev.cardwallet.applecard.data.DataSource
import dev.cardwallet.applecard.data.Period
import dev.cardwallet.applecard.data.Window
import java.time.LocalDate

@Composable
fun rememberAnalytics(vm: AppViewModel): Analytics {
    val data by vm.repo.data.collectAsState()
    val settings by vm.repo.settings.collectAsState()
    return remember(data, settings) { Analytics(data, settings) }
}

@Composable
fun HomeScreen(vm: AppViewModel, onExit: () -> Unit) {
    val a = rememberAnalytics(vm)
    val data = a.data
    var menu by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    WalletPage(
        onBack = onExit,
        leading = { QuickUpdateButton() },
        trailing = {
            PillGroup {
                PillIcon(Icons.Default.CalendarMonth, "Payments calendar") { vm.go(Screen.Payments) }
                PillIcon(Icons.Default.CreditCard, "Card information") { vm.go(Screen.CardInfo) }
                PillIcon(Icons.Default.MoreHoriz, "More") { menu = true }
            }
            if (menu) MoreMenu(vm, a, onDismiss = { menu = false })
        },
        overlay = {
            SearchFab(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp)) { vm.go(Screen.Search) }
        },
    ) {
        item {
            CardArt(a.cycleCategories, data.summary.lastFour, paidOff = a.paidOff, modifier = Modifier.padding(top = 4.dp).clickable { vm.go(Screen.CardInfo) })
        }
        if (vm.needsSignIn.value && data.source != DataSource.NONE) item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wallet.Surface).clickable { vm.go(Screen.Web("", "Sign In")) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sign In Again", style = Wallet.Headline)
                    Text("Apple ended your card.apple.com session. You're seeing your last synced data" +
                        (data.lastSyncEpoch?.let { " from ${Fmt.relative(it).lowercase()}" } ?: "") + ".", style = Wallet.Footnote)
                }
                Text("Sign In", color = Wallet.Blue, fontSize = 16.sp)
            }
        } else if (vm.backgroundSyncing.value) item {
            SyncProgressCard(vm.syncProgress.floatValue, vm.syncStep.value)
        } else if (data.source != DataSource.NONE && data.lastSyncEpoch != null) item {
            Text("Updated ${Fmt.relative(data.lastSyncEpoch).lowercase()}", style = Wallet.Footnote, modifier = Modifier.padding(start = 4.dp))
        }
        if (data.source == DataSource.NONE && !vm.backgroundSyncing.value) item {
            Column(Modifier.fillMaxWidth().clip(GroupShape).background(Wallet.Surface).padding(18.dp)) {
                Text("Sign In to Apple Card", style = Wallet.Title2)
                Text("Sign in with your Apple Account on card.apple.com to see your balance, payments, transactions and savings. " +
                    "Nothing is shown until you sign in.", style = Wallet.Subhead.copy(color = Wallet.Secondary), modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Sign In", Modifier.fillMaxWidth()) { vm.go(Screen.Web("", "Sign In")) }
                Text("Import exported transactions instead", color = Wallet.Blue, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 12.dp).clickable { vm.go(Screen.Account) })
            }
        }
        if (data.source == DataSource.LIVE && data.transactions.isEmpty() && !vm.backgroundSyncing.value) item {
            MissingTransactionsCard(vm)
        }
        item { Tiles(vm, a) }
        item {
            GroupCard {
                ListRow(
                    "Savings Account", leading = { SavingsBadge() }, divider = false,
                    trailing = { data.savings?.let { Text(Fmt.money(it.balance), style = Wallet.Body.copy(color = Wallet.Secondary)) } },
                    onClick = { vm.go(Screen.Savings) },
                )
            }
        }
        if (a.installmentsDue.isNotEmpty()) item { InstallmentDueCard(vm, a) }
        item {
            SectionHeader("Latest Card Transactions", trailing = {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Wallet.Surface2).clickable { vm.go(Screen.TxList(today.year, today.monthValue)) },
                    contentAlignment = Alignment.Center) { Icon(Icons.Default.FilterList, "All", tint = Wallet.Secondary, modifier = Modifier.size(16.dp)) }
            })
        }
        item {
            val latest = a.latest(12)
            GroupCard {
                if (latest.isEmpty()) Text("No transactions yet", style = Wallet.Footnote, modifier = Modifier.padding(16.dp))
                latest.forEachIndexed { i, t -> TxRow(t, divider = i != latest.lastIndex) { vm.go(Screen.TxDetail(t.id)) } }
            }
        }
        val months = a.monthsOf(today.year)
        if (months.isNotEmpty()) {
            item { SectionHeader(today.year.toString()) }
            item {
                GroupCard {
                    months.forEachIndexed { i, (m, count) ->
                        ListRow(Fmt.month(m), "$count Transactions", leading = { ListBadge() }, divider = i != months.lastIndex,
                            onClick = { vm.go(Screen.TxList(today.year, m)) })
                    }
                }
            }
        }
        val years = a.previousYears()
        if (years.isNotEmpty()) {
            item { SectionHeader("Previous Years") }
            item {
                GroupCard {
                    years.forEachIndexed { i, (y, count) ->
                        ListRow("Transactions in $y", "$count Transactions", leading = { ListBadge() }, divider = i != years.lastIndex,
                            onClick = { vm.go(Screen.TxList(y)) })
                    }
                }
            }
        }
        item {
            FootnoteText(
                "Apple Card is issued by the bank named on card.apple.com. This app is an unofficial client: it shows the information your own " +
                    "card.apple.com session provides and stores it only on this device.",
                Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Tiles(vm: AppViewModel, a: Analytics) {
    val s = a.data.summary
    Row(Modifier.fillMaxWidth().height(250.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(Modifier.weight(1f).fillMaxWidth(), onClick = { vm.go(Screen.Balance) }) {
                Text("Card Balance", style = Wallet.Subhead)
                Text(Fmt.money(a.cardBalance), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                a.available?.let { Text("${Fmt.money(it)} Available", style = Wallet.Footnote) }
                    ?: if (a.data.source == DataSource.CSV) Text("Estimated from imported activity", style = Wallet.Footnote) else Unit
            }
            Tile(Modifier.weight(1.15f).fillMaxWidth(), onClick = { vm.go(Screen.Activity(Period.YEAR)) }) {
                Text("Yearly Activity", style = Wallet.Subhead)
                if (a.yearCashKnown) Text("+${Fmt.money(a.yearCash)} Daily Cash", style = Wallet.Footnote)
                Spacer(Modifier.weight(1f))
                SpendBars(a.buckets(Window.current(Period.YEAR)), Modifier.fillMaxWidth().height(44.dp),
                    highlightIndex = LocalDate.now().monthValue - 1, barWidthFraction = 0.5f)
            }
        }
        Tile(Modifier.weight(1f).fillMaxHeight(), onClick = { if (a.data.source == DataSource.NONE) vm.go(Screen.Web("", "Sign In")) else vm.go(Screen.Pay) }) {
            val remaining = a.remainingStatement
            val due = s.paymentDueEpoch?.let { Fmt.localDate(it) }
            if (a.data.source == DataSource.NONE) {
                Text("Payments", style = Wallet.Subhead)
                Text("Sign in to see what's due.", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            } else if (remaining <= 0.005) {
                Text("No Payment Due", style = Wallet.Subhead)
                val prev = a.statementMonthName
                Text("You've paid your $prev balance.", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            } else {
                Text("Payment Due", style = Wallet.Subhead)
                Text(Fmt.money(remaining), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                if (due != null) Text("Due ${due.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${due.dayOfMonth}", style = Wallet.Subhead.copy(color = Wallet.Secondary))
                s.minimumPayment?.takeIf { it > 0 }?.let { Text("Minimum ${Fmt.money(it)}", style = Wallet.Footnote) }
            }
            Spacer(Modifier.weight(1f))
            val connected = a.data.source != DataSource.NONE
            Box(Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(Wallet.Surface3)
                .clickable { if (connected) vm.go(Screen.Pay) else vm.go(Screen.Web("", "Sign In")) },
                contentAlignment = Alignment.Center) {
                Text(if (!connected) "Sign In" else if (remaining <= 0.005) "Pay More" else "Pay", style = Wallet.Headline)
            }
        }
    }
}

/** This month's installment payment, shown only while some of it is still owed and payable. */
@Composable
private fun InstallmentDueCard(vm: AppViewModel, a: Analytics) {
    val plans = a.installmentsDue
    val amount = a.installmentDueAmount
    val single = plans.singleOrNull()
    val due = plans.mapNotNull { it.nextDueEpoch }.minOrNull() ?: a.data.summary.paymentDueEpoch
    val dueText = due?.let { Fmt.localDate(it) }?.let { "Due ${it.month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() }} ${it.dayOfMonth}" }
    Row(
        Modifier.fillMaxWidth().clip(GroupShape).background(Wallet.Surface)
            .clickable { if (single != null) vm.go(Screen.Installment(single.id)) else vm.go(Screen.Installments) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (single != null) MerchantIcon(single.merchant ?: single.name, dev.cardwallet.applecard.data.Category.SHOPPING, size = 32.dp, imageUrl = single.imageUrl)
        else Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Wallet.Orange), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.CalendarMonth, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // Same title/subtitle styles as the Savings Account row above it.
            Text(if (single != null) "Installment Due" else "Installments Due", style = Wallet.Headline, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(listOfNotNull(single?.name ?: "${plans.size} plans", dueText).joinToString(" · "),
                style = Wallet.Subhead.copy(color = Wallet.Secondary), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(Fmt.money(amount), style = Wallet.Headline)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.height(34.dp).clip(CircleShape).background(Wallet.Surface3).clickable { vm.go(Screen.Payment(amount)) }
            .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text("Pay", style = Wallet.Headline)
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier.clip(GroupShape).background(Wallet.Surface).clickable(onClick = onClick).padding(14.dp), content = content)
}

@Composable
fun SavingsBadge() {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF64D2FF), androidx.compose.ui.graphics.Color(0xFF0A84FF)))),
        contentAlignment = Alignment.Center) { Icon(Icons.Default.AccountBalance, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp)) }
}

@Composable
fun ListBadge() {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Wallet.Bg), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, null, tint = Wallet.Text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MoreMenu(vm: AppViewModel, a: Analytics, onDismiss: () -> Unit) {
    Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, 140), onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(260.dp).shadow(24.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Wallet.Surface2.copy(alpha = 0.97f)).padding(vertical = 6.dp)) {
            @Composable fun item(icon: ImageVector, title: String, sub: String? = null, go: () -> Unit) {
                Row(Modifier.fillMaxWidth().clickable { onDismiss(); go() }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = Wallet.Text, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(title, style = Wallet.Callout)
                        if (sub != null) Text(sub, style = Wallet.Caption)
                    }
                }
            }
            item(Icons.Default.Payments, "Payments", a.upcomingPayments().size.let { if (it == 0) "Nothing scheduled" else "$it upcoming" }) { vm.go(Screen.Payments) }
            item(Icons.Default.Schedule, "Autopay", if (a.autopayOn) "On" else "Off") { vm.go(Screen.Web("", "Autopay", "Open Payments → Set Up Autopay")) }
            item(Icons.Default.Repeat, "Recurring", "${a.recurring().size} merchants") { vm.go(Screen.Recurring) }
            item(Icons.Default.CalendarMonth, "Monthly Installments") { vm.go(Screen.Installments) }
            item(Icons.Default.Star, "Rewards & Offers") { vm.go(Screen.Rewards) }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = 6.dp, color = Wallet.Bg.copy(alpha = 0.35f))
            item(Icons.Default.Sync, "Sync with card.apple.com") { vm.go(Screen.Web()) }
            item(Icons.Default.AttachMoney, "Statements") { vm.go(Screen.Balance) }
            item(Icons.Default.Info, "Account Details") { vm.go(Screen.Account) }
            item(Icons.Default.SupportAgent, "Support") { vm.go(Screen.Support) }
        }
    }
}


/** Top-left of the home screen: a quick Update pill, only while a newer version is available. */
@Composable
private fun QuickUpdateButton() {
    val state by dev.cardwallet.applecard.update.Updater.state.collectAsState()
    val release = when (val st = state) {
        is dev.cardwallet.applecard.update.UpdateState.Available -> st.release
        is dev.cardwallet.applecard.update.UpdateState.Downloading -> st.release
        is dev.cardwallet.applecard.update.UpdateState.Installing -> st.release
        else -> null
    }
    androidx.compose.animation.AnimatedVisibility(release != null,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.8f),
        exit = androidx.compose.animation.fadeOut()) {
        Row(
            Modifier.height(44.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Wallet.Blue)
                .clickable { dev.cardwallet.applecard.update.Updater.sheetOpen.value = true }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.SystemUpdate, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Update", color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Shown when you're signed in but no transactions came through: a fallback and the diagnostics. */
@Composable
private fun MissingTransactionsCard(vm: AppViewModel) {
    val report by vm.repo.report.collectAsState()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val problem = report.lastOrNull { it.startsWith("✗") }
    Column(Modifier.fillMaxWidth().clip(GroupShape).background(Wallet.Surface).padding(16.dp)) {
        Text("Transactions Haven’t Loaded", style = Wallet.Headline)
        Text(
            "Your balance synced, but Apple's transaction export didn't come through." +
                (problem?.let { "\nLast problem: ${it.removePrefix("✗ ")}" } ?: ""),
            style = Wallet.Footnote, modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Sync Now", Modifier.fillMaxWidth()) { vm.go(Screen.Web("", "Sync")) }
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Export from card.apple.com Instead", Modifier.fillMaxWidth(), dark = true) {
            vm.go(Screen.Web("/statements", "Get Transactions", "Tap Export Transactions, choose CSV and the dates you want, then Export"))
        }
        if (report.isNotEmpty()) Text("Copy Sync Report", color = Wallet.Blue, fontSize = 15.sp,
            modifier = Modifier.padding(top = 12.dp).clickable {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(report.joinToString("\n"))); vm.say("Sync report copied")
            })
    }
}

/** While the app reads your account after you sign in or open it: a progress bar with the current step. */
@Composable
private fun SyncProgressCard(progress: Float, step: String) {
    val shown by androidx.compose.animation.core.animateFloatAsState(progress, androidx.compose.animation.core.tween(450), label = "sync")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wallet.Surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Updating from card.apple.com", style = Wallet.Subhead, modifier = Modifier.weight(1f))
            Text("${(shown * 100).toInt()}%", style = Wallet.Footnote)
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = { shown },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(6.dp).clip(CircleShape),
            color = Wallet.Blue, trackColor = Wallet.Bg, drawStopIndicator = {}, gapSize = 0.dp,
        )
        if (step.isNotBlank()) Text(step, style = Wallet.Footnote)
    }
}
