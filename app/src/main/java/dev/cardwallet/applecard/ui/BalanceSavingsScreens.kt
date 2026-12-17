package dev.cardwallet.applecard.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.Transaction
import java.time.LocalDate
import java.time.YearMonth

@Composable
private fun KV(label: String, value: String, divider: Boolean = true, valueColor: Color = Wallet.Secondary) {
    ListRow(label, trailing = { Text(value, style = Wallet.Body.copy(color = valueColor)) }, showChevron = false, divider = divider)
}

@Composable
fun BalanceScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val ctx = LocalContext.current
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) {
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(toCsv(a.tx).toByteArray()) } }
                .onSuccess { vm.say("Exported ${a.tx.size} transactions") }.onFailure { vm.say("Export failed") }
        }
    }

    WalletPage(onBack = { vm.back() }, title = "Balance Details") {
        item { Text("Balance Details", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text("Card Balance", style = Wallet.Subhead)
                    Text(Fmt.money(a.cardBalance), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                    a.available?.let { Text("${Fmt.money(it)} Available", style = Wallet.Footnote) }
                }
            }
        }
        item {
            GroupCard {
                KV("${a.statementMonthName} Balance", Fmt.money(a.previousMonthBalance))
                KV("New Spending", Fmt.money(a.newSpending))
                KV("Payments and Credits", "+" + Fmt.money(a.paymentsAndCredits), divider = false)
            }
            FootnoteText("New spending will also include any pending transactions.", Modifier.padding(top = 6.dp))
        }
        item {
            GroupCard {
                ListRow("Installment Balance", trailing = { Text(Fmt.money(a.installmentBalance), style = Wallet.Body.copy(color = Wallet.Secondary)) },
                    onClick = { vm.go(Screen.Installments) })
                ListRow("Payments", trailing = {
                    Text(a.upcomingPayments().size.let { if (it == 0) "None scheduled" else "$it upcoming" }, style = Wallet.Body.copy(color = Wallet.Secondary))
                }, divider = false, onClick = { vm.go(Screen.Payments) })
            }
        }
        item {
            GroupCard {
                KV("Credit Limit", a.creditLimit?.let(Fmt::money) ?: "—")
                KV("Total Balance", Fmt.money(a.totalBalance))
                KV("Available Credit", a.available?.let(Fmt::money) ?: "—", divider = a.data.summary.apr != null)
                a.data.summary.apr?.let { KV("APR", "%.2f%%".format(it), divider = false) }
            }
            if (a.data.source == dev.cardwallet.applecard.data.DataSource.CSV) FootnoteText("Balances are estimated from imported transactions. Sign in to card.apple.com for exact figures.", Modifier.padding(top = 6.dp))
        }
        item { SectionHeader("Statements") }
        item {
            GroupCard {
                ListRow("Export Transactions", titleColor = Wallet.Blue, showChevron = false, divider = false,
                    onClick = { exporter.launch("Apple Card Transactions ${LocalDate.now()}.csv") })
            }
        }
        item {
            val st = a.statements()
            GroupCard {
                st.forEachIndexed { i, s ->
                    val ym = YearMonth.of(s.year, s.month)
                    ListRow(
                        "${Fmt.month(s.month)} ${s.year}",
                        periodLabel(s, ym),
                        leading = { DocBadge() },
                        trailing = { Text(Fmt.money(s.balance), style = Wallet.Body) },
                        divider = i != st.lastIndex,
                        onClick = { vm.go(Screen.Statement(s.year, s.month)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DocBadge() {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Wallet.Bg), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, tint = Wallet.Text, modifier = Modifier.size(20.dp))
    }
}

/** "Nov 1 - Nov 30, 2026", using the real statement period when Apple provided it. */
private fun periodLabel(s: dev.cardwallet.applecard.data.Statement, ym: YearMonth): String {
    fun short(d: LocalDate) = d.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() } + " " + d.dayOfMonth
    val open = s.openingDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: ym.atDay(1)
    val close = s.closingDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: ym.atEndOfMonth()
    return "${short(open)} - ${short(close)}, ${close.year}"
}

fun toCsv(tx: List<Transaction>): String = buildString {
    appendLine("Transaction Date,Clearing Date,Description,Merchant,Category,Type,Amount (USD),Purchased By")
    fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    tx.forEach { t ->
        val d = "%02d/%02d/%04d".format(t.date.monthValue, t.date.dayOfMonth, t.date.year)
        appendLine(listOf(q(d), q(if (t.pending) "" else d), q(t.description), q(t.merchant), q(t.category.label),
            q(t.type.name.lowercase().replaceFirstChar { it.uppercase() }), q("%.2f".format(t.amount)), q("")).joinToString(","))
    }
}

@Composable
fun StatementScreen(vm: AppViewModel, year: Int, month: Int) {
    val a = rememberAnalytics(vm)
    val list = a.tx.filter { it.date.year == year && it.date.monthValue == month }
    val st = a.statements().firstOrNull { it.year == year && it.month == month }
    WalletPage(onBack = { vm.back() }, title = "${Fmt.month(month)} $year") {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("${Fmt.month(month)} $year", style = Wallet.LargeTitle)
                st?.let { Text("Statement balance ${Fmt.money(it.balance)}", style = Wallet.Subhead.copy(color = Wallet.Secondary)) }
            }
        }
        item {
            GroupCard {
                KV("Spending", Fmt.money(list.filter { it.amount > 0 }.sumOf { it.amount }))
                KV("Payments and Credits", "+" + Fmt.money(-list.filter { it.amount < 0 }.sumOf { it.amount }))
                KV("Daily Cash", "+" + Fmt.money(list.sumOf { it.dailyCash }), divider = false)
            }
        }
        item {
            GroupCard {
                ListRow("Download PDF Statement", "Opens Statements on card.apple.com", titleColor = Wallet.Blue, divider = false,
                    onClick = { vm.go(Screen.Web("/statements", "Statements", "Choose ${Fmt.month(month)} $year to download the PDF")) })
            }
        }
        item { SectionHeader("Transactions") }
        item { GroupCard { list.forEachIndexed { i, t -> TxRow(t, i != list.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } } }
    }
}

@Composable
fun SavingsScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val s = a.data.savings
    var range by remember { mutableIntStateOf(4) }
    WalletPage(onBack = { vm.back() }, title = "Savings", trailing = {
        CircleButton(Icons.Default.MoreHoriz, "More") { vm.go(Screen.Web("/savings", "Savings", "")) }
    }) {
        item { Text("Savings", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        if (s == null) {
            item {
                GroupCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("No savings data yet", style = Wallet.Headline)
                        Text("Open Savings on card.apple.com while signed in and its balance and activity will appear here.", style = Wallet.Footnote)
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("Open card.apple.com") { vm.go(Screen.Web("/savings", "Savings", "")) }
                    }
                }
            }
            return@WalletPage
        }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Row {
                        Text("Current Balance", style = Wallet.Subhead.copy(color = Wallet.Secondary), modifier = Modifier.weight(1f))
                        s.apy?.let { Text("%.2f%% APY".format(it), style = Wallet.Subhead) }
                    }
                    Text(Fmt.money(s.balance), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                    Spacer(Modifier.height(10.dp))
                    val now = System.currentTimeMillis()
                    val day = 86_400_000L
                    val cutoff = when (range) { 0 -> now - 7 * day; 1 -> now - 31 * day; 2 -> now - 183 * day; 3 -> now - 366 * day; else -> 0L }
                    val pts = s.history.filter { it.first >= cutoff }.ifEmpty { listOf(now - day to s.balance, now to s.balance) }
                    LineChart(pts, Modifier.fillMaxWidth().height(160.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(pts.first().first.let { Fmt.long(Fmt.localDate(it)) }, style = Wallet.Caption, modifier = Modifier.weight(1f))
                        Text("Today", style = Wallet.Caption)
                    }
                    Spacer(Modifier.height(10.dp))
                    SegmentedControl(listOf("W", "M", "6M", "Y", "All"), range, Modifier.fillMaxWidth()) { range = it }
                }
            }
        }
        if (s.apy != null || s.interestYtd != null) item {
            GroupCard {
                if (s.apy != null) ListRow("Interest Rate", "Your savings currently earn %.2f%% APY.".format(s.apy),
                    leading = { Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(Wallet.Bg), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Percent, null, tint = Wallet.Text) } }, showChevron = false,
                    divider = s.interestYtd != null || s.interestTotal != null)
                s.interestYtd?.let { KV("Interest Paid This Year", "+" + Fmt.money(it), divider = s.interestTotal != null) }
                s.interestTotal?.let { KV("Total Interest Earned", "+" + Fmt.money(it), divider = false) }
            }
            if (s.interestYtd != null) FootnoteText("Interest compounds daily and is paid once a month.", Modifier.padding(top = 6.dp))
        }
        item { SectionHeader("Latest Transactions") }
        item {
            val tx = s.transactions.take(30)
            GroupCard {
                if (tx.isEmpty()) Text("No savings transactions yet", style = Wallet.Footnote, modifier = Modifier.padding(16.dp))
                tx.forEachIndexed { i, t ->
                    ListRow(t.title, t.subtitle.ifEmpty { null }, Fmt.relative(t.epochMillis),
                        leading = { if (t.title.startsWith("Interest")) Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Wallet.Bg), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Percent, null, tint = Wallet.Text) } else MerchantIcon("$", dev.cardwallet.applecard.data.Category.OTHER, dev.cardwallet.applecard.data.TxType.DAILY_CASH) },
                        trailing = { Text(Fmt.money(t.amount), style = Wallet.Body) }, showChevron = false, divider = i != tx.lastIndex)
                }
            }
        }
        item {
            FootnoteText("Savings accounts are provided by the partner bank shown on card.apple.com. Figures here mirror what your signed-in session reports.", Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
fun LineChart(points: List<Pair<Long, Double>>, modifier: Modifier) {
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val minX = points.first().first.toDouble(); val maxX = points.last().first.toDouble()
        val maxY = points.maxOf { it.second } * 1.1; val minY = 0.0
        fun pt(p: Pair<Long, Double>) = Offset(
            ((p.first - minX) / (maxX - minX).coerceAtLeast(1.0) * size.width).toFloat(),
            (size.height - (p.second - minY) / (maxY - minY).coerceAtLeast(1.0) * size.height).toFloat(),
        )
        val line = Path().apply { points.forEachIndexed { i, p -> val o = pt(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Color(0xFF5AC8FA).copy(alpha = 0.45f), Color(0xFF5AC8FA).copy(alpha = 0.05f))))
        drawPath(line, Color(0xFF5AC8FA), style = Stroke(4f))
        listOf(0.33f, 0.66f).forEach { f -> drawLine(Wallet.Separator, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1f) }
    }
}
