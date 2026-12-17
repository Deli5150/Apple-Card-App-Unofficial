package dev.cardwallet.applecard.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.max

private object Fmt0 { fun month(m: Int) = java.time.Month.of(m).name.lowercase().replaceFirstChar { it.uppercase() } }

enum class Period { WEEK, MONTH, YEAR }

enum class PaymentKind { SCHEDULED, POSTED, DUE }

/** One thing on the payments calendar: a scheduled payment, a posted payment or the due date. */
data class PaymentEvent(
    val date: LocalDate,
    val kind: PaymentKind,
    /** null when it isn't known yet (e.g. autopay of the statement balance a few months out). */
    val amount: Double?,
    val title: String,
    val detail: String,
    val bank: BankAccount? = null,
    val pending: Boolean = false,
    val txId: String? = null,
)

/** A window of time on the Activity screen: [start, endExclusive). */
data class Window(val period: Period, val start: LocalDate) {
    val endExclusive: LocalDate = when (period) {
        Period.WEEK -> start.plusWeeks(1)
        Period.MONTH -> start.plusMonths(1)
        Period.YEAR -> start.plusYears(1)
    }
    fun previous() = Window(period, when (period) {
        Period.WEEK -> start.minusWeeks(1); Period.MONTH -> start.minusMonths(1); Period.YEAR -> start.minusYears(1)
    })
    fun contains(d: LocalDate) = !d.isBefore(start) && d.isBefore(endExclusive)

    companion object {
        fun current(p: Period, today: LocalDate = LocalDate.now()) = Window(p, when (p) {
            Period.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            Period.MONTH -> today.withDayOfMonth(1)
            Period.YEAR -> today.withDayOfYear(1)
        })
        fun offset(p: Period, back: Int, today: LocalDate = LocalDate.now()): Window {
            var w = current(p, today); repeat(back) { w = w.previous() }; return w
        }
    }
}

data class Bucket(val label: String, val byCategory: Map<Category, Double>) { val total get() = byCategory.values.sum() }

data class GroupRow(val key: String, val category: Category, val count: Int, val total: Double, val previousTotal: Double)

/** Everything derived from the raw transactions, so screens stay simple. */
class Analytics(val data: CardData, private val settings: Repository.Settings, private val today: LocalDate = LocalDate.now()) {
    val tx = data.transactions

    val creditLimit: Double? = settings.creditLimitOverride ?: data.summary.creditLimit

    /** When the source can't tell us the balance (CSV), estimate it from the running total. */
    val cardBalance: Double = data.summary.cardBalance ?: max(0.0, tx.filter { it.type != TxType.INSTALLMENT }.sumOf { it.amount })
    val installmentBalance: Double = data.summary.installmentBalance ?: 0.0
    val totalBalance: Double = data.summary.totalBalance ?: (cardBalance + installmentBalance)
    val available: Double? = data.summary.availableCredit ?: creditLimit?.let { it - totalBalance }
    val balanceIsEstimate = data.summary.cardBalance == null
    /** Purchases that haven't posted yet. They're part of the card balance but can't be paid until they post. */
    val pendingBalance: Double = if (data.summary.cardBalance != null) max(0.0, data.summary.pendingPurchases ?: 0.0)
        else tx.filter { it.pending && it.amount > 0 && it.type != TxType.INSTALLMENT }.sumOf { it.amount }
    /** What card.apple.com lets you pay right now: the card balance without pending purchases. */
    val payableBalance: Double = max(0.0, cardBalance - pendingBalance)

    /** Active installment plans with part of this month's payment still owed. */
    val installmentsDue: List<InstallmentPlan> =
        if (payableBalance > 0.005) data.installments.filter { it.active && (it.dueNow ?: 0.0) > 0.005 } else emptyList()
    /** What's owed on them this month, limited to what can be paid right now. */
    val installmentDueAmount: Double =
        kotlin.math.min(Math.round(installmentsDue.sumOf { it.dueNow ?: 0.0 } * 100) / 100.0, payableBalance)

    private val monthStart = today.withDayOfMonth(1)
    private val sm = data.summary
    val lastStatement: Statement? = data.statements.maxByOrNull { it.closingDay ?: "%04d-%02d-99".format(it.year, it.month) }
    /** Balance on the most recent statement (Wallet's "<Month> Balance"). */
    val previousMonthBalance: Double = lastStatement?.balance ?: sm.statementBalance ?: 0.0
    /** Month the latest statement covers; falls back to last calendar month. */
    val statementMonthName: String = Fmt0.month(lastStatement?.month ?: today.minusMonths(1).monthValue)
    private val cycleStart: LocalDate = lastStatement?.closingDay?.let { runCatching { LocalDate.parse(it).plusDays(1) }.getOrNull() } ?: monthStart
    /** Spending since the last statement, including pending, exactly as Apple reports it when synced. */
    val newSpending: Double = sm.cyclePurchases?.let { it + (sm.pendingPurchases ?: 0.0) }
        ?: tx.filter { it.amount > 0 && !it.date.isBefore(cycleStart) }.sumOf { it.amount }
    val paymentsAndCredits: Double = sm.cyclePaymentsAndCredits?.let { kotlin.math.abs(it) }
        ?: -tx.filter { it.amount < 0 && !it.date.isBefore(cycleStart) }.sumOf { it.amount }
    /** Spending colours for the card: this statement cycle, or the last 30 days if the cycle is still empty. */
    val cycleCategories: Map<Category, Double> = tx.filter { it.isSpend && !it.date.isBefore(cycleStart) }
        .ifEmpty { tx.filter { it.isSpend && !it.date.isBefore(today.minusDays(30)) } }
        .groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } }
    val paidOff: Boolean = cardBalance <= 0.005

    val remainingStatement: Double = sm.remainingStatementBalance ?: max(0.0, previousMonthBalance - paymentsAndCredits)

    private val statementRewardsThisYear = data.statements.filter { it.year == today.year && it.rewardsEarned != null }
    /** Daily Cash this year: from statements when synced (exact), else computed from known transaction rates. */
    val yearCash: Double = if (statementRewardsThisYear.isNotEmpty()) statementRewardsThisYear.sumOf { it.rewardsEarned ?: 0.0 }
        else tx.filter { it.date.year == today.year }.sumOf { it.dailyCash }
    val yearCashKnown: Boolean = statementRewardsThisYear.isNotEmpty() || tx.any { it.cashPercent != null }

    /** Daily Cash per statement month for [year], newest first. */
    fun cashByMonth(year: Int): List<Pair<Int, Double>> {
        val st = data.statements.filter { it.year == year && it.rewardsEarned != null }
        return if (st.isNotEmpty()) st.map { it.month to (it.rewardsEarned ?: 0.0) }.filter { it.second > 0 }.sortedByDescending { it.first }
        else (1..12).map { m -> m to tx.filter { it.date.year == year && it.date.monthValue == m }.sumOf { it.dailyCash } }
            .filter { it.second > 0 }.reversed()
    }

    fun latest(n: Int = 10) = tx.take(n)

    /** Month → count for the given year, newest month first. */
    fun monthsOf(year: Int): List<Pair<Int, Int>> =
        tx.filter { it.date.year == year }.groupingBy { it.date.monthValue }.eachCount().toList().sortedByDescending { it.first }

    fun previousYears(): List<Pair<Int, Int>> =
        tx.filter { it.date.year < today.year }.groupingBy { it.date.year }.eachCount().toList().sortedByDescending { it.first }

    fun inWindow(w: Window) = tx.filter { w.contains(it.date) }
    fun spendIn(w: Window) = inWindow(w).filter { it.isSpend }

    fun buckets(w: Window): List<Bucket> {
        val spend = spendIn(w)
        fun bucket(label: String, f: (Transaction) -> Boolean) =
            Bucket(label, spend.filter(f).groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } })
        return when (w.period) {
            Period.YEAR -> (1..12).map { m -> bucket(java.time.Month.of(m).name.take(3).lowercase().replaceFirstChar { it.uppercase() }) { it.date.monthValue == m } }
            Period.MONTH -> (1..w.start.lengthOfMonth()).map { d -> bucket(if (d == 1 || d % 7 == 1) d.toString() else "") { it.date.dayOfMonth == d } }
            Period.WEEK -> (0..6).map { i -> val day = w.start.plusDays(i.toLong()); bucket(day.dayOfWeek.name.take(1)) { it.date == day } }
        }
    }

    fun byCategory(w: Window): List<GroupRow> {
        val cur = spendIn(w).groupBy { it.category }
        val prev = spendIn(w.previous()).groupBy { it.category }
        return cur.map { (c, l) -> GroupRow(c.label, c, l.size, l.sumOf { it.amount }, prev[c].orEmpty().sumOf { it.amount }) }
            .sortedByDescending { it.total }
    }

    fun byMerchant(w: Window): List<GroupRow> {
        val cur = spendIn(w).groupBy { it.merchant }
        val prev = spendIn(w.previous()).groupBy { it.merchant }
        return cur.map { (m, l) -> GroupRow(m, l.first().category, l.size, l.sumOf { it.amount }, prev[m].orEmpty().sumOf { it.amount }) }
            .sortedByDescending { it.total }
    }

    fun largest(w: Window, n: Int = 3) = spendIn(w).sortedByDescending { it.amount }.take(n)
    fun frequent(w: Window, n: Int = 3) = byMerchant(w).sortedByDescending { it.count }.take(n)

    /** Spend so far in this window vs the same point of the previous window. */
    fun comparison(w: Window): Double {
        val elapsed = today.toEpochDay() - w.start.toEpochDay()
        val prev = w.previous()
        val cutoff = prev.start.plusDays(elapsed)
        val prevSoFar = spendIn(prev).filter { it.date.isBefore(cutoff.plusDays(1)) }.sumOf { it.amount }
        val cur = spendIn(w).sumOf { it.amount }
        return if (w.contains(today)) cur - prevSoFar else cur - spendIn(prev).sumOf { it.amount }
    }

    /** Totals for the previous N complete windows (for the Highlights "average" card). */
    fun history(p: Period, n: Int): List<Pair<String, Double>> {
        var w = Window.current(p, today).previous()
        val out = mutableListOf<Pair<String, Double>>()
        repeat(n) {
            val label = when (p) { Period.YEAR -> w.start.year.toString(); Period.MONTH -> w.start.month.name.take(3); Period.WEEK -> "${w.start.monthValue}/${w.start.dayOfMonth}" }
            out += label to spendIn(w).sumOf { it.amount }
            w = w.previous()
        }
        return out.reversed().dropWhile { it.second == 0.0 }
    }

    data class Credits(val payments: Double, val paymentCount: Int, val refunds: Double, val refundCount: Int, val adjustments: Double, val adjustmentCount: Int)

    fun credits(w: Window): Credits {
        val l = inWindow(w).filter { it.amount < 0 }
        val p = l.filter { it.type == TxType.PAYMENT }
        val r = l.filter { it.type == TxType.REFUND }
        val a = l.filter { it.type != TxType.PAYMENT && it.type != TxType.REFUND }
        return Credits(-p.sumOf { it.amount }, p.size, -r.sumOf { it.amount }, r.size, -a.sumOf { it.amount }, a.size)
    }

    fun cashIn(w: Window) = inWindow(w).sumOf { it.dailyCash }
    fun cashCount(w: Window) = inWindow(w).count { it.dailyCash > 0 }

    /** Recurring: same merchant charged in at least 3 different months with similar amounts. */
    fun recurring(): List<Pair<String, List<Transaction>>> = tx.filter { it.isSpend }.groupBy { it.merchant }
        .mapNotNull { (m, l) ->
            val months = l.map { it.date.year * 12 + it.date.monthValue }.toSet()
            val amounts = l.map { "%.0f".format(it.amount) }.groupingBy { it }.eachCount()
            if (months.size >= 3 && amounts.values.max() >= 3) m to l else null
        }.sortedByDescending { it.second.first().epochMillis }

    fun installments() = tx.filter { it.type == TxType.INSTALLMENT }

    // ---- payments calendar -------------------------------------------------------------------

    val dueDate: LocalDate? = sm.paymentDueEpoch?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
    val autopayOn: Boolean = sm.autoPay == true || data.scheduledPayments.any { it.frequency.recurring }
    val primaryBank: BankAccount? = data.scheduledPayments.firstNotNullOfOrNull { it.bank } ?: data.bankAccounts.firstOrNull()

    /** Every date [p] runs on between [from] and [to] (inclusive). */
    private fun occurrences(p: ScheduledPayment, from: LocalDate, to: LocalDate): List<LocalDate> {
        val zone = java.time.ZoneId.systemDefault()
        val start = p.scheduledEpoch?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val out = mutableListOf<LocalDate>()
        fun add(d: LocalDate) { if (!d.isBefore(from) && !d.isAfter(to)) out += d }
        when (p.frequency) {
            PayFrequency.NOW, PayFrequency.ONCE -> start?.let(::add)
            PayFrequency.WEEKLY, PayFrequency.BIWEEKLY -> {
                val step = if (p.frequency == PayFrequency.WEEKLY) 7L else 14L
                var d = start ?: from
                while (d.isBefore(from)) d = d.plusDays(step)
                while (!d.isAfter(to)) { add(d); d = d.plusDays(step) }
            }
            PayFrequency.MONTHLY -> {
                val day = p.scheduledDay ?: start?.dayOfMonth ?: return emptyList()
                var m = java.time.YearMonth.from(from)
                while (!m.atDay(1).isAfter(to)) { add(m.atDay(minOf(day, m.lengthOfMonth()))); m = m.plusMonths(1) }
            }
            PayFrequency.DUE_DATE -> {
                val due = dueDate ?: return emptyList()
                val endOfMonth = due.dayOfMonth == due.lengthOfMonth()
                var m = java.time.YearMonth.from(due)
                while (!m.atDay(1).isAfter(to)) {
                    add(if (endOfMonth) m.atEndOfMonth() else m.atDay(minOf(due.dayOfMonth, m.lengthOfMonth())))
                    m = m.plusMonths(1)
                }
            }
        }
        return out
    }

    /** What a scheduled payment will pay; the balance-based presets are only known for the next one. */
    private fun amountFor(p: ScheduledPayment, first: Boolean): Double? = when (p.preset) {
        PayPreset.FIXED, PayPreset.PLAN -> p.amount
        PayPreset.MINIMUM -> if (first) sm.minimumPayment else null
        PayPreset.STATEMENT -> if (first) remainingStatement.takeIf { it > 0.005 } else null
    }

    private fun scheduledTitle(p: ScheduledPayment) = if (p.frequency.recurring) "Autopay" else "Scheduled Payment"
    private fun scheduledDetail(p: ScheduledPayment) = buildList {
        add(if (p.frequency.recurring) p.frequency.label else "One-Time Payment")
        if (p.preset != PayPreset.FIXED) add(p.preset.label)
    }.joinToString(" · ")

    /** Scheduled payments still to come, from today out to [days] days. */
    fun upcomingPayments(days: Long = 120): List<PaymentEvent> {
        val to = today.plusDays(days)
        return data.scheduledPayments.flatMap { p ->
            occurrences(p, today, to).mapIndexed { i, d ->
                PaymentEvent(d, PaymentKind.SCHEDULED, amountFor(p, i == 0), scheduledTitle(p), scheduledDetail(p), p.bank)
            }
        }.sortedBy { it.date }
    }

    /** Payments that reached the card (newest first). */
    fun postedPayments(): List<PaymentEvent> = tx.filter { it.type == TxType.PAYMENT && it.amount < 0 }.map {
        PaymentEvent(it.date, PaymentKind.POSTED, -it.amount, "Payment", it.description.takeIf { d -> d.isNotBlank() && d != it.merchant } ?: it.merchant,
            pending = it.pending, txId = it.id)
    }

    /** Everything for the calendar month [month]. */
    fun paymentEvents(month: java.time.YearMonth): List<PaymentEvent> {
        val from = month.atDay(1); val to = month.atEndOfMonth()
        val scheduled = data.scheduledPayments.flatMap { p ->
            val dates = occurrences(p, today, to.coerceAtLeast(today))
            dates.mapIndexedNotNull { i, d ->
                if (d.isBefore(from) || d.isAfter(to)) null
                else PaymentEvent(d, PaymentKind.SCHEDULED, amountFor(p, i == 0), scheduledTitle(p), scheduledDetail(p), p.bank)
            }
        }
        val posted = postedPayments().filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
        val due = buildList {
            data.statements.forEach { st ->
                val d = st.dueEpoch?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() } ?: return@forEach
                if (!d.isBefore(from) && !d.isAfter(to) && d != dueDate)
                    add(PaymentEvent(d, PaymentKind.DUE, st.balance, "${Fmt0.month(st.month)} Balance Due", "Statement balance"))
            }
            dueDate?.takeIf { !it.isBefore(from) && !it.isAfter(to) }?.let {
                add(PaymentEvent(it, PaymentKind.DUE, remainingStatement.takeIf { r -> r > 0.005 },
                    "Payment Due", if (remainingStatement > 0.005) "Remaining statement balance" else "$statementMonthName balance paid"))
            }
        }
        return (scheduled + posted + due).sortedWith(compareBy({ it.date }, { it.kind.ordinal }))
    }

    /** A payment already on its way that a new payment could duplicate (scheduled soon or still pending). */
    val paymentInFlight: PaymentEvent? = upcomingPayments(4).firstOrNull { !it.date.isAfter(today.plusDays(3)) }
        ?: postedPayments().firstOrNull { it.pending }

    /** Statement list; computed from transactions when the source didn't provide one. */
    fun statements(): List<Statement> {
        if (data.statements.isNotEmpty()) return data.statements.sortedByDescending { it.year * 100 + it.month }
        return tx.filter { it.date.isBefore(monthStart) }.groupBy { it.date.year * 100 + it.date.monthValue }
            .map { (k, l) -> Statement(k / 100, k % 100, l.filter { it.amount > 0 }.sumOf { it.amount }) }
            .sortedByDescending { it.year * 100 + it.month }
    }
}
