package dev.cardwallet.applecard.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max
import kotlin.math.round
import kotlin.random.Random

/** Realistic sample data so the app is fully explorable before you sign in or import a CSV. */
object DemoData {
    private data class M(val name: String, val cat: Category, val min: Double, val max: Double, val weight: Int, val method: PayMethod)

    private val merchants = listOf(
        M("Corner Pizza Co.", Category.FOOD, 14.0, 42.0, 6, PayMethod.CARD_NUMBER),
        M("Golden Arches Grill", Category.FOOD, 6.0, 24.0, 10, PayMethod.APPLE_PAY),
        M("Bean & Leaf Coffee", Category.FOOD, 4.5, 11.0, 8, PayMethod.APPLE_PAY),
        M("FreshMart Groceries", Category.FOOD, 25.0, 140.0, 5, PayMethod.APPLE_PAY),
        M("Pixel Games Store", Category.ENTERTAINMENT, 2.5, 60.0, 7, PayMethod.CARD_NUMBER),
        M("Steamline Games", Category.ENTERTAINMENT, 5.0, 40.0, 3, PayMethod.CARD_NUMBER),
        M("Cinema 12", Category.ENTERTAINMENT, 12.0, 38.0, 2, PayMethod.APPLE_PAY),
        M("Apple", Category.SERVICES, 0.99, 14.99, 5, PayMethod.APPLE_PAY),
        M("Cloud Storage Plus", Category.SERVICES, 2.99, 9.99, 2, PayMethod.CARD_NUMBER),
        M("Volt Supercharger", Category.TRANSPORTATION, 8.0, 32.0, 7, PayMethod.APPLE_PAY),
        M("Metro Transit", Category.TRANSPORTATION, 2.9, 30.0, 3, PayMethod.APPLE_PAY),
        M("RideShare", Category.TRANSPORTATION, 9.0, 45.0, 2, PayMethod.APPLE_PAY),
        M("Urban Threads", Category.SHOPPING, 25.0, 120.0, 3, PayMethod.APPLE_PAY),
        M("Mega Online Market", Category.SHOPPING, 9.0, 160.0, 7, PayMethod.CARD_NUMBER),
        M("Glaze Software", Category.SHOPPING, 8.0, 70.0, 4, PayMethod.CARD_NUMBER),
        M("Home & Hardware", Category.SHOPPING, 15.0, 90.0, 2, PayMethod.APPLE_PAY),
        M("Neighborhood Pharmacy", Category.HEALTH, 8.0, 65.0, 1, PayMethod.APPLE_PAY),
        M("SkyWay Airlines", Category.TRAVEL, 80.0, 320.0, 1, PayMethod.CARD_NUMBER),
    )

    fun generate(now: ZonedDateTime = ZonedDateTime.now()): CardData {
        val rnd = Random(20261205)
        val zone = ZoneId.systemDefault()
        val today = now.toLocalDate()
        val start = today.minusYears(3).withDayOfYear(1)
        val totalWeight = merchants.sumOf { it.weight }
        val tx = mutableListOf<Transaction>()
        var d = start
        var n = 0
        while (!d.isAfter(today)) {
            val perDay = rnd.nextInt(0, 4)
            repeat(perDay) {
                var pick = rnd.nextInt(totalWeight)
                val m = merchants.first { pick -= it.weight; pick < 0 }
                val amt = round((m.min + rnd.nextDouble() * (m.max - m.min)) * 100) / 100
                val hour = rnd.nextInt(8, 22)
                val ts = d.atTime(hour, rnd.nextInt(60)).atZone(zone).toInstant().toEpochMilli()
                val pct = when {
                    m.name == "Apple" -> 3
                    m.method == PayMethod.APPLE_PAY -> 2
                    else -> 1
                }
                val ageDays = today.toEpochDay() - d.toEpochDay()
                tx += Transaction(
                    id = "demo-${n++}", epochMillis = ts, merchant = m.name, amount = amt,
                    category = m.cat, method = m.method, cashPercent = pct,
                    pending = ageDays <= 1 && rnd.nextBoolean(), source = "demo",
                    location = listOf("Brooklyn, NY", "Queens, NY", "New York, NY", "Online").random(rnd),
                )
            }
            d = d.plusDays(1)
        }
        // A big purchase on installments + a few one-offs, so "Largest Transactions" looks real.
        val installStart = today.minusMonths(8).withDayOfMonth(4)
        var inst = installStart
        while (!inst.isAfter(today)) {
            tx += Transaction("demo-inst-$inst", inst.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), "Desktop Mini Computer",
                amount = 49.92, type = TxType.INSTALLMENT, category = Category.SHOPPING, method = PayMethod.INSTALLMENTS, cashPercent = 3, source = "demo")
            inst = inst.plusMonths(1)
        }
        tx += Transaction("demo-big-1", today.minusMonths(3).withDayOfMonth(12).atTime(15, 20).atZone(zone).toInstant().toEpochMilli(),
            "Apple Store", amount = 1628.29, category = Category.SHOPPING, method = PayMethod.APPLE_PAY, cashPercent = 3, source = "demo")
        tx += Transaction("demo-big-2", today.minusMonths(4).withDayOfMonth(16).atTime(11, 5).atZone(zone).toInstant().toEpochMilli(),
            "Handheld Console Co.", amount = 540.89, category = Category.SHOPPING, method = PayMethod.CARD_NUMBER, cashPercent = 1, source = "demo")
        tx += Transaction("demo-refund", today.minusMonths(2).withDayOfMonth(3).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            "Mega Online Market", amount = -3.97, type = TxType.REFUND, source = "demo")

        // Monthly payments that keep the balance low, like a real account.
        val statements = mutableListOf<Statement>()
        var month = start.withDayOfMonth(1)
        var carried = 0.0
        while (month.isBefore(today.withDayOfMonth(1))) {
            val end = month.plusMonths(1).minusDays(1)
            val spent = tx.filter { it.amount > 0 && !it.date.isBefore(month) && !it.date.isAfter(end) }.sumOf { it.amount }
            val stmt = round((carried + spent) * 100) / 100
            statements += Statement(month.year, month.monthValue, stmt)
            // pay it off across a couple of payments the following month
            val payDay = end.plusDays(rnd.nextLong(3, 20))
            if (!payDay.isAfter(today)) {
                val partial = round(stmt * 0.3 * 100) / 100
                tx += payment(payDay.minusDays(2), partial, zone)
                tx += payment(payDay, round((stmt - partial) * 100) / 100, zone)
                carried = 0.0
            } else carried = stmt
            month = month.plusMonths(1)
        }
        val thisMonth = today.withDayOfMonth(1)
        val newSpending = tx.filter { it.amount > 0 && !it.date.isBefore(thisMonth) && it.type == TxType.PURCHASE }.sumOf { it.amount }
        val paymentsThisMonth = -tx.filter { it.amount < 0 && !it.date.isBefore(thisMonth) }.sumOf { it.amount }
        val lastStatement = statements.lastOrNull()?.balance ?: 0.0
        val cardBalance = max(0.0, round((lastStatement + newSpending - paymentsThisMonth) * 100) / 100)
        val installmentBalance = 1644.59
        val limit = 15500.0

        // Savings: grows with daily cash + interest.
        val savingsTx = mutableListOf<SavingsTx>()
        val hist = mutableListOf<Pair<Long, Double>>()
        var bal = 4200.0
        val cashByDay = tx.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.dailyCash } }
        var sd = today.minusYears(3).plusMonths(4)
        while (!sd.isAfter(today)) {
            val cash = cashByDay[sd] ?: 0.0
            if (cash > 0) {
                bal += cash
                if (today.toEpochDay() - sd.toEpochDay() < 60) savingsTx += SavingsTx(ms(sd, zone), "Apple Card", "Daily Cash", round(cash * 100) / 100)
            }
            if (sd.dayOfMonth == 1) {
                val interest = round(bal * 0.035 / 12 * 100) / 100
                bal += interest
                if (today.toEpochDay() - sd.toEpochDay() < 60) savingsTx += SavingsTx(ms(sd, zone), "Interest Paid", "Added to Balance", interest)
            }
            if (sd == today.minusYears(2).withDayOfMonth(5)) { bal += 11_500.0; savingsTx += SavingsTx(ms(sd, zone), "Transfer In", "From Bank", 11_500.0) }
            if (sd == today.minusYears(1).minusMonths(9)) bal -= 6_000.0
            if (sd == today.minusYears(1).minusMonths(5)) bal -= 4_800.0
            if (sd == today.minusYears(1).minusMonths(1)) bal -= 2_900.0
            if (sd.dayOfWeek.value == 7) hist += ms(sd, zone) to round(bal * 100) / 100
            sd = sd.plusDays(1)
        }
        hist += ms(today, zone) to round(bal * 100) / 100

        return CardData(
            source = DataSource.DEMO,
            summary = AccountSummary(
                cardBalance = cardBalance,
                availableCredit = round((limit - cardBalance - installmentBalance) * 100) / 100,
                creditLimit = limit,
                statementBalance = lastStatement,
                remainingStatementBalance = 0.0,
                installmentBalance = installmentBalance,
                totalBalance = round((cardBalance + installmentBalance) * 100) / 100,
                minimumPayment = 0.0,
                paymentDueEpoch = today.withDayOfMonth(1).plusMonths(2).minusDays(1).atTime(23, 59).atZone(zone).toInstant().toEpochMilli(),
                lastFour = "1234",
                holderName = null,
            ),
            transactions = tx.sortedByDescending { it.epochMillis },
            statements = statements,
            savings = Savings(round(bal * 100) / 100, 3.50, hist, savingsTx.sortedByDescending { it.epochMillis }),
            lastSyncEpoch = null,
        )
    }

    private fun ms(d: LocalDate, zone: ZoneId) = d.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    private fun payment(d: LocalDate, amt: Double, zone: ZoneId) = Transaction(
        "demo-pay-$d-$amt", d.atTime(8, 30).atZone(zone).toInstant().toEpochMilli(), "Payment",
        description = "From Checking (••••6185)", amount = -amt, type = TxType.PAYMENT, source = "demo",
    )
}
