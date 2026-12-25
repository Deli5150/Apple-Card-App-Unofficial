package dev.cardwallet.applecard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cardwallet.applecard.AppViewModel
import dev.cardwallet.applecard.Screen
import dev.cardwallet.applecard.data.PayMethod
import dev.cardwallet.applecard.data.TxType

@Composable
fun TxListScreen(vm: AppViewModel, year: Int, month: Int?) {
    val a = rememberAnalytics(vm)
    val list = a.tx.filter { it.date.year == year && (month == null || it.date.monthValue == month) }
    val title = if (month != null) "${Fmt.month(month)} $year" else "Transactions in $year"
    WalletPage(onBack = { vm.back() }, title = title) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text(title, style = Wallet.LargeTitle)
                val spent = list.filter { it.isSpend }.sumOf { it.amount }
                Text("${list.size} Transactions · ${Fmt.money(spent)} spent", style = Wallet.Subhead.copy(color = Wallet.Secondary))
            }
        }
        if (month == null) {
            // group by month inside a year
            list.groupBy { it.date.monthValue }.toSortedMap(reverseOrder()).forEach { (m, l) ->
                item { SectionHeader(Fmt.month(m)) }
                item { GroupCard { l.forEachIndexed { i, t -> TxRow(t, i != l.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } } }
            }
        } else {
            item { GroupCard { list.forEachIndexed { i, t -> TxRow(t, i != list.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } } }
        }
    }
}

@Composable
fun TxDetailScreen(vm: AppViewModel, id: String) {
    val a = rememberAnalytics(vm)
    val t = a.tx.firstOrNull { it.id == id }
    WalletPage(onBack = { vm.back() }, title = t?.merchant) {
        if (t == null) { item { Text("Transaction not found", style = Wallet.Headline) }; return@WalletPage }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MerchantIcon(t.merchant, t.category, t.type, size = 72.dp)
                Spacer(Modifier.height(12.dp))
                Text(t.merchant, style = Wallet.Title2, textAlign = TextAlign.Center)
                t.location?.let { Text(it, style = Wallet.Subhead.copy(color = Wallet.Secondary)) }
                Spacer(Modifier.height(10.dp))
                Text(Fmt.signedCredit(t.amount), fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                Text(Fmt.dateTime(t.epochMillis), style = Wallet.Subhead.copy(color = Wallet.Secondary))
            }
        }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text(if (t.pending) "Pending" else "Status: Complete", style = Wallet.Headline)
                    if (t.method != PayMethod.UNKNOWN) Text(t.method.label, style = Wallet.Subhead.copy(color = Wallet.Secondary))
                    Text(when (t.type) {
                        TxType.PAYMENT -> "Payment"; TxType.REFUND -> "Refund"; TxType.INSTALLMENT -> "Monthly Installment"
                        TxType.INTEREST -> "Interest Charge"; TxType.ADJUSTMENT -> "Adjustment"; TxType.FEE -> "Fee"
                        TxType.CREDIT -> "Credit"; TxType.DAILY_CASH -> "Daily Cash"; TxType.PURCHASE -> t.category.label
                    }, style = Wallet.Subhead.copy(color = Wallet.Secondary))
                }
            }
        }
        if (t.isSpend) item {
            GroupCard {
                ListRow("Daily Cash", t.cashPercent?.let { "$it% · Added to Savings" } ?: "Rate not reported by this data source",
                    leading = { MerchantIcon("$", t.category, TxType.DAILY_CASH, 36.dp) },
                    trailing = { if (t.cashPercent != null) Text("+" + Fmt.money(t.dailyCash), style = Wallet.Body) }, showChevron = false, divider = false)
            }
        }
        if (t.description != t.merchant) item {
            GroupCard { ListRow("Description", t.description, showChevron = false, divider = false) }
        }
        item {
            GroupCard {
                ListRow("Show All ${t.merchant} Transactions", titleColor = Wallet.Blue, onClick = { pendingSearch = t.merchant; vm.go(Screen.Search) })
                ListRow("Report an Issue", titleColor = Wallet.Red, divider = false, onClick = { vm.go(Screen.Web("", "Report an Issue", "Find this transaction and choose Report an Issue")) })
            }
        }
    }
}

/** Lets a detail page open Search with text already filled in. */
internal var pendingSearch: String? = null

@Composable
fun SearchScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    var q by remember { mutableStateOf(pendingSearch.orEmpty()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (pendingSearch == null) focus.requestFocus(); pendingSearch = null }
    val results = remember(q, a) {
        if (q.isBlank()) emptyList() else {
            val s = q.trim().lowercase()
            a.tx.filter { t ->
                s in t.merchant.lowercase() || s in t.description.lowercase() || s in t.category.label.lowercase() ||
                    Fmt.money(kotlin.math.abs(t.amount)).contains(s) || "%.2f".format(kotlin.math.abs(t.amount)).startsWith(s)
            }.take(200)
        }
    }
    WalletPage(onBack = { vm.back() }, title = "Search") {
        item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wallet.Surface2).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, null, tint = Wallet.Secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Merchants, categories, amounts", style = Wallet.Body.copy(color = Wallet.Secondary))
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = Wallet.Body, cursorBrush = SolidColor(Wallet.Blue),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus))
                }
            }
        }
        if (q.isNotBlank()) {
            item {
                Text("${results.size} results · ${Fmt.money(results.filter { it.isSpend }.sumOf { it.amount })} spent", style = Wallet.Footnote,
                    modifier = Modifier.padding(start = 4.dp))
            }
            item { GroupCard { results.forEachIndexed { i, t -> TxRow(t, i != results.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } } }
        } else {
            item { SectionHeader("Categories") }
            item {
                GroupCard {
                    val cats = dev.cardwallet.applecard.data.Category.entries
                    cats.forEachIndexed { i, c -> ListRow(c.label, leading = { CategoryTile(c) }, divider = i != cats.lastIndex, onClick = { q = c.label }) }
                }
            }
        }
    }
}

@Composable
fun RecurringScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val rec = a.recurring()
    WalletPage(onBack = { vm.back() }, title = "Recurring") {
        item { Text("Recurring", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item { FootnoteText("Merchants that have charged you a similar amount in at least three different months.") }
        item {
            GroupCard {
                if (rec.isEmpty()) Text("No recurring charges found", style = Wallet.Footnote, modifier = Modifier.padding(16.dp))
                rec.forEachIndexed { i, (m, l) ->
                    val last = l.maxBy { it.epochMillis }
                    ListRow(m, "${l.size} charges · last ${Fmt.relative(last.epochMillis)}", leading = { MerchantIcon(m, last.category) },
                        trailing = { Text(Fmt.money(last.amount), style = Wallet.Body) }, divider = i != rec.lastIndex,
                        onClick = { pendingSearch = m; vm.go(Screen.Search) })
                }
            }
        }
    }
}

@Composable
fun InstallmentsScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val plans = a.data.installments
    val active = plans.filter { it.active }
    val finished = plans.filterNot { it.active }
    val charges = a.installments()
    WalletPage(onBack = { vm.back() }, title = "Monthly Installments") {
        item { Text("Monthly Installments", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            GroupCard {
                ListRow("Installment Balance", trailing = { Text(Fmt.money(a.installmentBalance), style = Wallet.Body.copy(color = Wallet.Secondary)) },
                    showChevron = false)
                ListRow("Monthly Payments", trailing = { Text(Fmt.money(active.sumOf { it.monthly ?: 0.0 }), style = Wallet.Body.copy(color = Wallet.Secondary)) },
                    showChevron = false)
                ListRow("Still Due This Month", trailing = { Text(Fmt.money(active.sumOf { it.dueNow ?: 0.0 }), style = Wallet.Body.copy(color = Wallet.Secondary)) },
                    showChevron = false, divider = false)
            }
        }
        if (plans.isEmpty() && a.data.source == dev.cardwallet.applecard.data.DataSource.NONE) item {
            FootnoteText("Sign in to see your installment plans.")
        } else if (plans.isEmpty()) item {
            FootnoteText("No installment plans found on your account.")
        }
        if (active.isNotEmpty()) {
            item { SectionHeader("Active") }
            item { GroupCard { active.forEachIndexed { i, p -> PlanRow(p, i != active.lastIndex) { vm.go(Screen.Installment(p.id)) } } } }
        }
        if (finished.isNotEmpty()) {
            item { SectionHeader("Completed") }
            item { GroupCard { finished.forEachIndexed { i, p -> PlanRow(p, i != finished.lastIndex) { vm.go(Screen.Installment(p.id)) } } } }
        }
        if (charges.isNotEmpty()) {
            item { SectionHeader("Installment Charges") }
            item { GroupCard { charges.forEachIndexed { i, t -> TxRow(t, i != charges.lastIndex) { vm.go(Screen.TxDetail(t.id)) } } } }
        }
    }
}

@Composable
private fun PlanRow(p: dev.cardwallet.applecard.data.InstallmentPlan, divider: Boolean, onClick: () -> Unit) {
    val paid = p.paidToDate ?: p.remaining?.let { p.total - it } ?: 0.0
    val progress = if (p.total > 0) (paid / p.total).toFloat().coerceIn(0f, 1f) else 0f
    Column {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            MerchantIcon(p.merchant ?: p.name, dev.cardwallet.applecard.data.Category.SHOPPING, size = 44.dp, imageUrl = p.imageUrl)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = Wallet.Headline, maxLines = 1)
                val sub = buildList {
                    p.monthly?.takeIf { p.active }?.let { add("${Fmt.money(it)}/mo") }
                    p.months?.let { add("$it months") }
                    p.merchant?.takeIf { it != p.name }?.let { add(it) }
                }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = Wallet.Subhead.copy(color = Wallet.Secondary), maxLines = 1)
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = if (p.active) Wallet.Green else Wallet.Secondary, trackColor = Wallet.Surface3, drawStopIndicator = {},
                )
                val tail = when {
                    !p.active -> p.endEpoch?.let { "Paid off ${Fmt.long(Fmt.localDate(it))}" } ?: "Completed"
                    p.nextDueEpoch != null -> "Next payment ${Fmt.long(Fmt.localDate(p.nextDueEpoch))}"
                    p.endEpoch != null -> "Ends ${Fmt.long(Fmt.localDate(p.endEpoch))}"
                    else -> null
                }
                if (tail != null) Text(tail, style = Wallet.Caption, modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.money(if (p.active) p.remaining ?: (p.total - paid) else p.total), style = Wallet.Body)
                Text(if (p.active) "remaining" else "total", style = Wallet.Caption)
            }
        }
        if (divider) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 70.dp), thickness = 0.5.dp, color = Wallet.Separator)
    }
}

@Composable
fun RewardsScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val year = java.time.LocalDate.now().year
    val byMonth = a.cashByMonth(year)
    WalletPage(onBack = { vm.back() }, title = "Rewards & Offers") {
        item { Text("Daily Cash", style = Wallet.LargeTitle, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp)) {
                    Text("Earned in $year", style = Wallet.Footnote)
                    Text("+" + Fmt.money(a.yearCash), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                    Text("Lifetime +" + Fmt.money(a.tx.sumOf { it.dailyCash }), style = Wallet.Subhead.copy(color = Wallet.Secondary))
                }
            }
        }
        item {
            GroupCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("How Daily Cash works", style = Wallet.Headline)
                    Text("3% at select merchants with Apple Pay, 2% with Apple Pay, 1% with the physical card or card number. It's added to your Savings or Apple Cash every day.",
                        style = Wallet.Subhead.copy(color = Wallet.Secondary))
                    if (!a.yearCashKnown) Text("Your imported data doesn't include payment method, so Daily Cash can't be calculated here. Sign in to sync it.",
                        style = Wallet.Footnote.copy(color = Wallet.Orange))
                }
            }
        }
        if (byMonth.isNotEmpty()) {
            item { SectionHeader("By Month") }
            item {
                GroupCard {
                    byMonth.forEachIndexed { i, (m, v) ->
                        ListRow(Fmt.month(m), trailing = { Text("+" + Fmt.money(v), style = Wallet.Body) }, showChevron = false, divider = i != byMonth.lastIndex)
                    }
                }
            }
        }
    }
}

@Composable
fun CardInfoScreen(vm: AppViewModel) {
    val a = rememberAnalytics(vm)
    val s = a.data.summary
    val store = vm.repo.savedCard
    var saved by remember { mutableStateOf(store.load()) }
    var editing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current

    fun commit() {
        val card = dev.cardwallet.applecard.data.SavedCard(name.trim(), number, expiry, code)
        if (card != saved) { store.save(card); saved = card }
    }
    fun toggleEdit() {
        if (editing) commit() else {
            name = saved.name.ifEmpty { s.holderName.orEmpty() }
            number = saved.number; expiry = saved.expiry; code = saved.code
        }
        editing = !editing
    }
    // Leaving the screen mid-edit keeps what was typed.
    val latestCommit by androidx.compose.runtime.rememberUpdatedState({ if (editing) commit() })
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { latestCommit() } }

    fun copy(label: String, value: String) {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        val clip = android.content.ClipData.newPlainText(label, value)
        // Keeps the value out of the clipboard preview and keyboard suggestions on Android 13+.
        clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        // Android 13+ shows its own copy confirmation.
        if (android.os.Build.VERSION.SDK_INT < 33) vm.say("$label copied")
    }

    val shownName = saved.name.ifEmpty { s.holderName.orEmpty() }
    WalletPage(onBack = { vm.back() }, title = "Card Information") {
        item { CardArt(a.cycleCategories, s.lastFour, paidOff = a.paidOff, modifier = Modifier.padding(top = 4.dp)) }
        item {
            SectionHeader("Virtual Card Number", trailing = {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (editing) Wallet.Blue else Wallet.Surface2)
                        .clickable { toggleEdit() }.padding(horizontal = 16.dp, vertical = 7.dp),
                ) { Text("Edit", color = Wallet.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            })
        }
        item {
            GroupCard {
                if (editing) {
                    CardField("Name", name, { name = it.filter { c -> c.isLetter() || c in " .'-" }.take(40) },
                        "Name on card", androidx.compose.ui.text.input.KeyboardType.Text)
                    CardField("Card Number", number, { number = it.filter(Char::isDigit).take(16) },
                        "0000 0000 0000 0000", androidx.compose.ui.text.input.KeyboardType.Number, GroupedDigits(listOf(4, 4, 4, 4), " "))
                    CardField("Expiration", expiry, { expiry = it.filter(Char::isDigit).take(4) },
                        "MM/YY", androidx.compose.ui.text.input.KeyboardType.Number, GroupedDigits(listOf(2, 2), "/"))
                    CardField("Security Code", code, { code = it.filter(Char::isDigit).take(3) },
                        "CVC", androidx.compose.ui.text.input.KeyboardType.Number, divider = false)
                } else {
                    CopyRow("Name", shownName) { copy("Name", shownName) }
                    CopyRow("Card Number", saved.number.chunked(4).joinToString(" "),
                        placeholder = s.lastFour?.let { "•••• $it" }) { copy("Card number", saved.number) }
                    CopyRow("Expiration", saved.expiry.chunked(2).joinToString("/")) { copy("Expiration", saved.expiry.chunked(2).joinToString("/")) }
                    CopyRow("Security Code", saved.code, divider = false) { copy("Security code", saved.code) }
                }
            }
        }
        item {
            FootnoteText(if (editing) "Card details are encrypted and kept only on this phone. They're never synced or sent anywhere."
                else "Tap a detail to copy it. Tap Edit to add or change your virtual card details from Apple's Wallet app.")
        }
        item {
            GroupCard {
                ListRow("Data Source", showChevron = false, trailing = { Text(a.data.source.label, style = Wallet.Body.copy(color = Wallet.Secondary), modifier = Modifier.padding(end = 6.dp)) })
                ListRow("Open card.apple.com", titleColor = Wallet.Blue, divider = false, onClick = { vm.go(Screen.Web()) })
            }
        }
    }
}

/** A read-only card detail: label on the left, value on the right; tapping copies it. */
@Composable
private fun CopyRow(title: String, value: String, placeholder: String? = null, divider: Boolean = true, onCopy: () -> Unit) {
    ListRow(title, showChevron = false, divider = divider, onClick = if (value.isNotEmpty()) onCopy else null, trailing = {
        Text(value.ifEmpty { placeholder ?: "Not added" }, style = Wallet.Body.copy(
            color = if (value.isEmpty()) Wallet.Tertiary else Wallet.Secondary), maxLines = 1,
            modifier = Modifier.padding(end = 6.dp))
    })
}

/** An editable card detail: label on the left, right-aligned field on the right. Tapping anywhere on the row focuses it. */
@Composable
private fun CardField(
    title: String, value: String, onChange: (String) -> Unit, hint: String,
    keyboard: androidx.compose.ui.text.input.KeyboardType,
    transform: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    divider: Boolean = true,
) {
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val focus = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.bringIntoViewRequester(bring)) {
        Row(
            Modifier.fillMaxWidth().clickable { focus.requestFocus() }
                .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = Wallet.Headline)
            Spacer(Modifier.width(16.dp))
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = Wallet.Body.copy(color = Wallet.Text, textAlign = TextAlign.End),
                cursorBrush = SolidColor(Wallet.Blue),
                visualTransformation = transform,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = keyboard,
                    capitalization = if (keyboard == androidx.compose.ui.text.input.KeyboardType.Text)
                        androidx.compose.ui.text.input.KeyboardCapitalization.Words else androidx.compose.ui.text.input.KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = if (divider) androidx.compose.ui.text.input.ImeAction.Next else androidx.compose.ui.text.input.ImeAction.Done,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusEvent {
                    if (it.isFocused) scope.launch { kotlinx.coroutines.delay(300); bring.bringIntoView() }
                },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterEnd) {
                        if (value.isEmpty()) Text(hint, style = Wallet.Body.copy(color = Wallet.Tertiary, textAlign = TextAlign.End), modifier = Modifier.fillMaxWidth())
                        inner()
                    }
                },
            )
        }
        if (divider) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 14.dp), thickness = 0.5.dp, color = Wallet.Separator)
    }
}

/** Shows digits in groups ("1234 5678 …", "12/27") without putting the separators into the value. */
private class GroupedDigits(private val groups: List<Int>, private val sep: String) : androidx.compose.ui.text.input.VisualTransformation {
    private val breaks = groups.runningReduce(Int::plus).dropLast(1)
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val raw = text.text
        val out = buildString { raw.forEachIndexed { i, c -> if (i > 0 && i in breaks) append(sep); append(c) } }
        val map = object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + breaks.count { it < offset } * sep.length
            override fun transformedToOriginal(offset: Int): Int {
                var o = offset
                breaks.forEach { b -> if (offset > b + (breaks.indexOf(b)) * sep.length) o -= sep.length }
                return o.coerceIn(0, raw.length)
            }
        }
        return androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(out), map)
    }
}


/** One installment plan: product, progress, monthly payment, schedule, and a way to pay ahead. */
@Composable
fun InstallmentDetailScreen(vm: AppViewModel, id: String) {
    val a = rememberAnalytics(vm)
    val p = a.data.installments.firstOrNull { it.id == id }
    WalletPage(onBack = { vm.back() }, title = p?.name, trailing = {
        if (p?.active == true) PrimaryButton("Pay More", Modifier.height(40.dp)) { vm.go(Screen.InstallmentPay(p.id)) }
    }) {
        if (p == null) { item { Text("Plan not found", style = Wallet.Headline) }; return@WalletPage }
        val paid = p.paidToDate ?: p.remaining?.let { p.total - it } ?: p.schedule.sumOf { it.paid }
        val remaining = p.remaining ?: (p.total - paid)
        item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                MerchantIcon(p.merchant ?: p.name, dev.cardwallet.applecard.data.Category.SHOPPING, size = 96.dp, imageUrl = p.imageUrl)
                Spacer(Modifier.height(12.dp))
                Text(p.name, style = Wallet.Title2, textAlign = TextAlign.Center)
                p.merchant?.takeIf { it != p.name }?.let { Text(it, style = Wallet.Subhead.copy(color = Wallet.Secondary)) }
                Spacer(Modifier.height(10.dp))
                Text(Fmt.money(if (p.active) remaining else p.total), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Wallet.Text)
                Text(if (p.active) "remaining of ${Fmt.money(p.total)}" else "paid in full", style = Wallet.Subhead.copy(color = Wallet.Secondary))
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { if (p.total > 0) (paid / p.total).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.padding(top = 14.dp).fillMaxWidth(0.8f).height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (p.active) Wallet.Green else Wallet.Secondary, trackColor = Wallet.Surface3, drawStopIndicator = {},
                )
            }
        }
        item {
            GroupCard {
                fun row(label: String, value: String, divider: Boolean = true): @Composable () -> Unit = {
                    ListRow(label, trailing = { Text(value, style = Wallet.Body.copy(color = Wallet.Secondary)) }, showChevron = false, divider = divider)
                }
                p.monthly?.let { row("Monthly Payment", Fmt.money(it))() }
                if (p.schedule.isNotEmpty()) row("Total Billed", Fmt.money(p.schedule.filter { it.billed() }.sumOf { it.amount }))()
                if (p.active) p.dueNow?.let { row("Still Due This Month", Fmt.money(it))() }
                if (p.active) p.nextDueEpoch?.let { row("Next Payment", Fmt.long(Fmt.localDate(it)))() }
                row("Paid So Far", Fmt.money(paid))()
                p.endEpoch?.let { row(if (p.active) "Ends" else "Ended", Fmt.long(Fmt.localDate(it)), divider = false)() }
            }
        }
        item { SectionHeader("Purchase") }
        item {
            GroupCard {
                fun row(label: String, value: String, divider: Boolean = true, color: androidx.compose.ui.graphics.Color = Wallet.Secondary): @Composable () -> Unit = {
                    ListRow(label, trailing = { Text(value, style = Wallet.Body.copy(color = color)) }, showChevron = false, divider = divider)
                }
                p.merchant?.let { row("Purchased From", it)() }
                p.merchantLocation?.let { row("Location", it)() }
                p.startEpoch?.let { row("Purchase Date", Fmt.dateTime(it))() }
                row("Total Financed", Fmt.money(p.total))()
                val plan = listOfNotNull(p.months?.let { "$it Months" }, p.aprPercent?.let { if (it == 0.0) "0% APR" else "%.2f%% APR".format(it) })
                if (plan.isNotEmpty()) row("Plan", plan.joinToString(" at "), divider = p.dailyCash != null)()
                p.dailyCash?.let { cash ->
                    row("Daily Cash Earned", "+" + Fmt.money(cash) + (p.dailyCashPercent?.let { " · $it%" } ?: ""), divider = false, color = Wallet.Green)()
                }
            }
        }
        if (p.schedule.isNotEmpty()) {
            item { SectionHeader("Payment Schedule") }
            item {
                val now = System.currentTimeMillis()
                GroupCard {
                    p.schedule.forEachIndexed { i, pay ->
                        val n = "Installment ${i + 1} of ${p.months ?: p.schedule.size}"
                        val (status, color) = when {
                            pay.isPaid -> "Paid" to Wallet.Green
                            pay.dueEpoch < now + 31L * 86_400_000 -> "Due" to Wallet.Orange
                            else -> "Upcoming" to Wallet.Secondary
                        }
                        ListRow(
                            Fmt.long(Fmt.localDate(pay.dueEpoch)), "$n · $status",
                            trailing = { Text(Fmt.money(pay.amount), style = Wallet.Body) },
                            titleColor = Wallet.Text, showChevron = false, divider = i != p.schedule.lastIndex,
                            leading = {
                                androidx.compose.foundation.layout.Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp))
                                    .background(color))
                            },
                        )
                    }
                }
            }
        }
    }
}
