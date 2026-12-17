package dev.cardwallet.applecard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Event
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.PaymentEvent
import dev.cardwallet.applecard.data.PaymentKind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private val ScheduledColor = Color(0xFF0A84FF)
private val PostedColor = Color(0xFF30D158)
private val DueColor = Color(0xFFFF9F0A)

private fun kindColor(k: PaymentKind) = when (k) {
    PaymentKind.SCHEDULED -> ScheduledColor
    PaymentKind.POSTED -> PostedColor
    PaymentKind.DUE -> DueColor
}

private fun shortMonth(d: LocalDate) = d.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
private fun shortDate(d: LocalDate) = "${shortMonth(d)} ${d.dayOfMonth}"

/** Payments: a month calendar of scheduled, posted and due payments, with the upcoming list below it. */
@Composable
fun PaymentsScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    val events = remember(a, month) { a.paymentEvents(month) }
    val upcoming = remember(a) { a.upcomingPayments() }
    val recent = remember(a) { a.postedPayments().take(8) }

    WalletPage(onBack = { vm.back() }, title = "Payments") {
        item { Text("Payments", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item { NextPaymentCard(a, upcoming.firstOrNull()) }
        item {
            GroupCard {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                    MonthHeader(month, onPrev = { month = month.minusMonths(1) }, onNext = { month = month.plusMonths(1) })
                    Spacer(Modifier.height(10.dp))
                    MonthGrid(month, today, selected, events) { selected = it }
                    Spacer(Modifier.height(12.dp))
                    Legend()
                }
            }
        }
        val dayEvents = events.filter { it.date == selected }
        if (dayEvents.isNotEmpty()) {
            item { SectionHeader(if (selected == today) "Today" else Fmt.long(selected)) }
            item { GroupCard { dayEvents.forEachIndexed { i, e -> EventRow(e, i != dayEvents.lastIndex) { e.txId?.let { vm.go(Screen.TxDetail(it)) } } } } }
        }
        item { SectionHeader("Upcoming Payments") }
        item {
            GroupCard {
                if (upcoming.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Event, null, tint = Wallet.Secondary, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("No Payments Scheduled", style = Wallet.Headline)
                        Text("Payments you schedule and autopay show up here.", style = Wallet.Subhead.copy(color = Wallet.Secondary), textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton("Set Up Autopay", Modifier.height(40.dp), dark = true) {
                            vm.go(Screen.Web("", "Autopay", "Open Payments → Set Up Autopay"))
                        }
                    }
                } else upcoming.forEachIndexed { i, e -> EventRow(e, i != upcoming.lastIndex) { selected = e.date; month = YearMonth.from(e.date) } }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recent Payments") }
            item { GroupCard { recent.forEachIndexed { i, e -> EventRow(e, i != recent.lastIndex) { e.txId?.let { vm.go(Screen.TxDetail(it)) } } } } }
        }
        item { SectionHeader("Autopay") }
        item {
            GroupCard {
                ListRow(
                    "Autopay", if (a.autopayOn) "On" + (a.primaryBank?.let { " · from ${it.label}" } ?: "") else "Off",
                    leading = { IconBadge(Icons.Default.Autorenew, if (a.autopayOn) PostedColor else Wallet.Surface3) },
                    trailing = { Text(if (a.autopayOn) "Manage" else "Set Up", style = Wallet.Body.copy(color = Wallet.Blue)) },
                    showChevron = false,
                    divider = a.data.bankAccounts.isNotEmpty(),
                    onClick = { vm.go(Screen.Web("", "Autopay", "Open Payments → Set Up Autopay")) },
                )
                a.data.bankAccounts.forEachIndexed { i, b ->
                    ListRow(b.name, "Account ending in ${b.suffix}", leading = { IconBadge(Icons.Default.AccountBalance, Wallet.Blue) },
                        showChevron = false, divider = i != a.data.bankAccounts.lastIndex)
                }
            }
            FootnoteText("Autopay and scheduled payments are set up and changed on card.apple.com.", Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun NextPaymentCard(a: dev.cardwallet.applecard.data.Analytics, next: PaymentEvent?) {
    Column(Modifier.fillMaxWidth().clip(GroupShape).background(Wallet.Surface).padding(16.dp)) {
        if (next != null) {
            Text(if (next.date == LocalDate.now()) "Next Payment · Today" else "Next Payment · ${Fmt.long(next.date)}", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            Text(next.amount?.let(Fmt::money) ?: "Statement Balance", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
            Text(listOfNotNull(next.title, next.bank?.label).joinToString(" · "), style = Wallet.Footnote)
        } else {
            Text("Next Payment", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            Text("None Scheduled", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
        }
        a.dueDate?.let { due ->
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wallet.Surface2).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(DueColor))
                Spacer(Modifier.width(10.dp))
                Text("Due ${shortDate(due)}", style = Wallet.Callout, modifier = Modifier.weight(1f))
                Text(if (a.remainingStatement > 0.005) Fmt.money(a.remainingStatement) else "Paid", style = Wallet.Callout.copy(
                    color = if (a.remainingStatement > 0.005) Wallet.Text else PostedColor, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun MonthHeader(month: YearMonth, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${Fmt.month(month.monthValue)} ${month.year}", style = Wallet.Title2, modifier = Modifier.weight(1f))
        Box(Modifier.size(36.dp).clip(CircleShape).background(Wallet.Surface2).clickable(onClick = onPrev), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", tint = Wallet.Text)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(36.dp).clip(CircleShape).background(Wallet.Surface2).clickable(onClick = onNext), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", tint = Wallet.Text)
        }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, today: LocalDate, selected: LocalDate, events: List<PaymentEvent>, onSelect: (LocalDate) -> Unit) {
    val byDay = events.groupBy { it.date }
    // Weeks start on Sunday, like the rest of the app.
    val lead = month.atDay(1).dayOfWeek.value % 7
    val cells = (0 until lead).map { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Row(Modifier.fillMaxWidth()) {
        listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY).forEach {
            Text(it.name.take(1), style = Wallet.Caption.copy(color = Wallet.Secondary, fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(6.dp))
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            (0 until 7).forEach { i ->
                val d = week.getOrNull(i)
                Box(Modifier.weight(1f).aspectRatio(0.92f), contentAlignment = Alignment.Center) {
                    if (d != null) DayCell(d, d == today, d == selected, byDay[d].orEmpty()) { onSelect(d) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate, isToday: Boolean, isSelected: Boolean, events: List<PaymentEvent>, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val bg = when { isSelected -> Color.White; else -> Color.Transparent }
        val fg = when { isSelected -> Color.Black; isToday -> Wallet.Blue; else -> Wallet.Text }
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(bg)
                .let { if (isToday && !isSelected) it.border(1.5.dp, Wallet.Blue, CircleShape) else it },
            contentAlignment = Alignment.Center,
        ) {
            Text("${d.dayOfMonth}", color = fg, fontSize = 16.sp, fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium)
        }
        Spacer(Modifier.height(3.dp))
        Row(Modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            events.map { it.kind }.distinct().forEach { k -> Box(Modifier.size(6.dp).clip(CircleShape).background(kindColor(k))) }
        }
    }
}

@Composable
private fun Legend() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        listOf("Scheduled" to ScheduledColor, "Posted" to PostedColor, "Due Date" to DueColor).forEachIndexed { i, (label, c) ->
            if (i > 0) Spacer(Modifier.width(16.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(c))
            Spacer(Modifier.width(6.dp))
            Text(label, style = Wallet.Caption.copy(color = Wallet.Secondary))
        }
    }
}

/** Date tile + title/detail + amount, for scheduled, posted and due entries alike. */
@Composable
private fun EventRow(e: PaymentEvent, divider: Boolean, onClick: () -> Unit) {
    val sub = if (e.kind == PaymentKind.POSTED) (if (e.pending) "Processing" else "Posted") else e.detail
    ListRow(
        e.title, sub, e.bank?.let { "From ${it.label}" },
        leading = { DateTile(e.date, kindColor(e.kind), done = e.kind == PaymentKind.POSTED && !e.pending) },
        trailing = {
            if (e.amount == null) Text("Varies", style = Wallet.Body.copy(color = Wallet.Secondary))
            else Text(
                if (e.kind == PaymentKind.POSTED) "+" + Fmt.money(e.amount) else Fmt.money(e.amount),
                style = Wallet.Body.copy(fontWeight = FontWeight.SemiBold, color = if (e.kind == PaymentKind.POSTED) PostedColor else Wallet.Text),
            )
        },
        showChevron = false, divider = divider, onClick = onClick,
    )
}

@Composable
private fun DateTile(d: LocalDate, accent: Color, done: Boolean) {
    Box {
        Column(Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).background(Wallet.Surface2),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(shortMonth(d).uppercase(), color = accent, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            Text("${d.dayOfMonth}", color = Wallet.Text, fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        if (done) Box(Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(PostedColor), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
        }
    }
}

@Composable
fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}
