package dev.cardwallet.applecard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.Analytics
import dev.cardwallet.applecard.data.Category
import dev.cardwallet.applecard.data.GroupRow
import dev.cardwallet.applecard.data.Period
import dev.cardwallet.applecard.data.Window
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun SegmentedControl(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.height(40.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(Wallet.Surface2).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier.weight(1f, fill = false).clip(CircleShape).background(if (i == selected) Wallet.Surface3 else Color.Transparent)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp).height(34.dp),
                contentAlignment = Alignment.Center,
            ) { Text(o, color = Wallet.Text, fontSize = 15.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

@Composable
fun ActivityScreen(vm: AppViewModel, initial: Period) {
    val a = rememberAnalytics(vm)
    var period by remember { mutableStateOf(initial) }
    val periods = listOf(Period.WEEK, Period.MONTH, Period.YEAR)

    Box(Modifier.fillMaxSize().background(Wallet.Bg)) {
        val pages = when (period) { Period.WEEK -> 104; Period.MONTH -> 60; Period.YEAR -> 8 }
        val pager = rememberPagerState(pageCount = { pages })
        HorizontalPager(pager, reverseLayout = true, key = { "$period-$it" }) { page ->
            val w = Window.offset(period, page)
            ActivityPage(vm, a, w)
        }
        // bottom balance bar
        Row(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp).fillMaxWidth()
                .shadow(20.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(Wallet.Surface2.copy(alpha = 0.96f))
                .clickable { vm.go(Screen.Balance) }.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Card Balance", style = Wallet.Footnote)
                Text(Fmt.money(a.cardBalance), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
            }
            PrimaryButton("Pay More", Modifier.height(42.dp)) { vm.go(Screen.Pay) }
        }
        // top bar: back + segmented control
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Wallet.Bg, Wallet.Bg.copy(alpha = 0.8f), Color.Transparent)))
                .windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { vm.back() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                SegmentedControl(listOf("Week", "Month", "Year"), periods.indexOf(period)) { period = periods[it] }
            }
            Spacer(Modifier.width(44.dp))
        }
    }
}

private fun title(w: Window): String {
    val today = LocalDate.now()
    return when (w.period) {
        Period.YEAR -> w.start.year.toString()
        Period.MONTH -> Fmt.month(w.start.monthValue) + if (w.start.year != today.year) " ${w.start.year}" else ""
        Period.WEEK -> if (w.contains(today)) "This Week" else "Week of ${w.start.monthValue}/${w.start.dayOfMonth}"
    }
}

@Composable
private fun ActivityPage(vm: AppViewModel, a: Analytics, w: Window) {
    val spend = a.spendIn(w)
    val total = spend.sumOf { it.amount }
    val diff = a.comparison(w)
    var byCategory by remember { mutableStateOf(true) }
    val periodWord = when (w.period) { Period.WEEK -> "week"; Period.MONTH -> "month"; Period.YEAR -> "year" }
    val back = Window.offset(w.period, 0).let { cur ->
        var n = 0; var x = cur; while (x.start.isAfter(w.start)) { x = x.previous(); n++ }; n
    }

    WalletPage(onBack = { vm.back() }, title = null) {
        item { Text(title(w), style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text("Total Spending", style = Wallet.Footnote)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Fmt.money(total), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                        if (abs(diff) > 0.5) {
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.size(20.dp).clip(CircleShape).background(Wallet.Surface3), contentAlignment = Alignment.Center) {
                                Icon(if (diff > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, null, tint = Wallet.Text, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    val ongoing = w.contains(LocalDate.now())
                    Text(
                        when {
                            abs(diff) < 0.5 -> "About the same as last $periodWord."
                            ongoing -> "So far, you've spent ${Fmt.money(abs(diff))} ${if (diff > 0) "more" else "less"} than last $periodWord at this time."
                            else -> "You spent ${Fmt.money(abs(diff))} ${if (diff > 0) "more" else "less"} than the previous $periodWord."
                        },
                        style = Wallet.Subhead,
                    )
                    Spacer(Modifier.height(14.dp))
                    val buckets = a.buckets(w)
                    val max = buckets.maxOfOrNull { it.total } ?: 0.0
                    Row {
                        Column(Modifier.weight(1f)) {
                            SpendBars(buckets, Modifier.fillMaxWidth().height(170.dp), barWidthFraction = if (w.period == Period.MONTH) 0.6f else 0.55f)
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                buckets.forEachIndexed { i, b ->
                                    val show = when (w.period) { Period.YEAR -> i % 2 == 0; else -> true }
                                    Text(if (show) b.label else "", style = Wallet.Caption, modifier = Modifier.weight(1f), maxLines = 1)
                                }
                            }
                        }
                        Column(Modifier.height(170.dp).padding(start = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            listOf(1.0, 2 / 3.0, 1 / 3.0, 0.0).forEach { Text(Fmt.compact(max * it), style = Wallet.Caption) }
                        }
                    }
                }
            }
        }
        item {
            GroupCard {
                ListRow("Daily Cash", "${a.cashCount(w)} Transactions", leading = { IconTile(Icons.Default.AttachMoney, Brush.linearGradient(listOf(Wallet.Yellow, Wallet.Orange))) },
                    trailing = { Text("+${Fmt.money(a.cashIn(w))}", style = Wallet.Body) }, onClick = { vm.go(Screen.Rewards) })
                ListRow("View Rewards & Offers", divider = false, onClick = { vm.go(Screen.Rewards) })
            }
        }
        item {
            SegmentedControl(listOf("By Category", "By Merchant"), if (byCategory) 0 else 1, Modifier.fillMaxWidth().padding(top = 8.dp)) { byCategory = it == 0 }
        }
        item {
            val rows = if (byCategory) a.byCategory(w) else a.byMerchant(w).take(12)
            GroupCard {
                if (rows.isEmpty()) Text("No spending in this period", style = Wallet.Footnote, modifier = Modifier.padding(16.dp))
                rows.forEachIndexed { i, r ->
                    GroupRowView(r, byCategory, i != rows.lastIndex) {
                        vm.go(Screen.Group(r.key, byCategory, if (byCategory) r.category.name else r.key, w.period, back))
                    }
                }
            }
        }
        item { SectionHeader("Highlights") }
        item { AverageCard(a, w.period) }
        val largest = a.largest(w)
        if (largest.isNotEmpty()) {
            item { SectionHeader("Largest Transactions") }
            item {
                GroupCard {
                    largest.forEachIndexed { i, t ->
                        ListRow(t.merchant, t.method.label.ifEmpty { t.category.label }, Fmt.relative(t.epochMillis),
                            leading = { MerchantIcon(t.merchant, t.category, t.type) },
                            trailing = { Column(horizontalAlignment = Alignment.End) { Text(Fmt.money(t.amount), style = Wallet.Body); t.cashPercent?.let { CashPill(it) } } },
                            divider = i != largest.lastIndex, onClick = { vm.go(Screen.TxDetail(t.id)) })
                    }
                }
            }
        }
        val freq = a.frequent(w)
        if (freq.isNotEmpty()) {
            item { SectionHeader("Frequent Merchants") }
            item {
                GroupCard {
                    freq.forEachIndexed { i, r ->
                        ListRow(r.key, "${r.count} Transactions", leading = { MerchantIcon(r.key, r.category) },
                            trailing = { Text(Fmt.money(r.total), style = Wallet.Body) }, divider = i != freq.lastIndex,
                            onClick = { vm.go(Screen.Group(r.key, false, r.key, w.period, back)) })
                    }
                }
            }
        }
        item { SectionHeader("Payments and Credits") }
        item {
            val c = a.credits(w)
            GroupCard {
                ListRow("Payments", "${c.paymentCount} Payments", leading = { IconTile(Icons.Default.AttachMoney, Brush.linearGradient(listOf(Wallet.Yellow, Wallet.Pink, Wallet.Purple))) },
                    trailing = { Text("+${Fmt.money(c.payments)}", style = Wallet.Body) }, showChevron = false)
                ListRow("Refunds", "${c.refundCount} Transaction${if (c.refundCount == 1) "" else "s"}", leading = { IconTile(Icons.Default.Autorenew, Brush.linearGradient(listOf(Wallet.Surface3, Wallet.Surface3))) },
                    trailing = { Text("+${Fmt.money(c.refunds)}", style = Wallet.Body) }, showChevron = false)
                ListRow("Adjustments", "${c.adjustmentCount} Transactions", leading = { IconTile(Icons.Default.Edit, Brush.linearGradient(listOf(Wallet.Surface3, Wallet.Surface3))) },
                    trailing = { Text("+${Fmt.money(c.adjustments)}", style = Wallet.Body) }, showChevron = false, divider = false)
            }
        }
    }
}

@Composable
fun IconTile(icon: ImageVector, brush: Brush) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(brush), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun GroupRowView(r: GroupRow, isCategory: Boolean, divider: Boolean, onClick: () -> Unit) {
    ListRow(
        r.key, "${r.count} Transactions",
        leading = { if (isCategory) CategoryTile(r.category) else MerchantIcon(r.key, r.category) },
        trailing = {
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.money(r.total), style = Wallet.Body)
                val d = r.total - r.previousTotal
                if (r.previousTotal > 0 && abs(d) >= 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (d > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, null, tint = Wallet.Secondary, modifier = Modifier.size(12.dp))
                    Text(Fmt.money(abs(d)), style = Wallet.Footnote)
                }
            }
        },
        divider = divider, onClick = onClick,
    )
}

@Composable
fun CategoryTile(c: Category) {
    val icon = when (c) {
        Category.SHOPPING -> Icons.Default.ShoppingBag
        Category.FOOD -> Icons.Default.Restaurant
        Category.ENTERTAINMENT -> Icons.Default.Star
        Category.SERVICES -> Icons.Default.Storefront
        Category.TRANSPORTATION -> Icons.Default.DirectionsCar
        Category.HEALTH -> Icons.Default.MonitorHeart
        Category.TRAVEL -> Icons.Default.Flight
        Category.OTHER -> Icons.Default.MoreHoriz
    }
    IconTile(icon, Brush.linearGradient(listOf(c.color, c.color)))
}

@Composable
private fun AverageCard(a: Analytics, p: Period) {
    val n = when (p) { Period.YEAR -> 6; Period.MONTH -> 12; Period.WEEK -> 12 }
    val hist = a.history(p, n)
    if (hist.isEmpty()) return
    val avg = hist.map { it.second }.average()
    val unit = when (p) { Period.YEAR -> "year"; Period.MONTH -> "month"; Period.WEEK -> "week" }
    GroupCard {
        Column(Modifier.padding(16.dp)) {
            Text("${hist.size}-${unit.replaceFirstChar { it.uppercase() }} Average", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = Wallet.Orange)
            Text("You spent an average of ${Fmt.money(avg)} per $unit over the last ${hist.size} ${unit}s.", style = Wallet.Headline)
            Spacer(Modifier.height(14.dp))
            val max = hist.maxOf { it.second }.coerceAtLeast(1.0)
            Box(Modifier.fillMaxWidth().height(140.dp)) {
                Canvas(Modifier.fillMaxSize().padding(bottom = 18.dp)) {
                    val slot = size.width / hist.size
                    val bw = slot * 0.62f
                    hist.forEachIndexed { i, (_, v) ->
                        val h = (v / max * size.height).toFloat()
                        drawRoundRect(Color(0xFF3A3A3C), Offset(i * slot + (slot - bw) / 2, size.height - h), Size(bw, h), CornerRadius(6f))
                    }
                    val y = (size.height - avg / max * size.height).toFloat()
                    drawLine(Brush.horizontalGradient(listOf(Wallet.Orange, Wallet.Pink, Wallet.Purple)), Offset(0f, y), Offset(size.width, y), strokeWidth = 6f)
                }
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    hist.forEach { (l, _) -> Text(l, style = Wallet.Caption, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1) }
                }
                Column(Modifier.align(Alignment.TopStart)) {
                    Text("Average Spend", style = Wallet.Caption)
                    Text(Fmt.money(avg), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Wallet.Pink)
                    Text("per $unit", style = Wallet.Caption)
                }
            }
        }
    }
}

/** Drill-down: all transactions in a category or at a merchant for the chosen period. */
@Composable
fun GroupScreen(vm: AppViewModel, s: Screen.Group) {
    val a = rememberAnalytics(vm)
    val w = Window.offset(s.period, s.back)
    val list = a.spendIn(w).filter { if (s.byCategory) it.category.name == s.key else it.merchant == s.key }
    WalletPage(onBack = { vm.back() }, title = s.title) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text(s.title, style = Wallet.LargeTitle)
                Text("${title(w)} · ${Fmt.money(list.sumOf { it.amount })}", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            }
        }
        item {
            GroupCard { list.forEachIndexed { i, t -> TxRow(t, i != list.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } }
        }
    }
}
