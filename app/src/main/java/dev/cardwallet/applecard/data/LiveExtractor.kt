package dev.cardwallet.applecard.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Reads the JSON that card.apple.com gets from Apple's servicing API
 * (https://servicing-api-card.apple.com/ccs/v1/web/…). Field names come from the site's own
 * response validators, so each endpoint is read exactly rather than guessed:
 *
 *  users/accounts/                    { userInfo{firstName}, accounts[{account{accountId}}] }
 *  users/accounts/{id}                { accountDetails{currentBalance, availableCredit, creditLimit,
 *                                       remainingBalanceDue, remainingMinDue, paymentDueDate,
 *                                       installmentBalance, purchases, pendingPurchases,
 *                                       paymentsAndCredits, rewardsBalance}, paymentSummary{autoPay} }
 *  users/accounts/{id}/statements     { statements[{statementBalance, minimumDue, purchases,
 *                                       paymentsAndCredits, closingDate, paymentDueDate, rewardsEarned}] }
 *  savings/users/accounts/{id}        { accountDetails{currentBalance, availableBalance, apy} }
 *  savings/users/accounts/{id}/documents { statements[{closingBalance, closingDate, interestEarned,
 *                                       totalDailyCashDeposits}] }
 *  users/accounts/{id}/payments       { payments[{paymentReferenceIdentifier, state, fundingSource{…},
 *                                       paymentDetails{frequency, preset, amount?, scheduledDate?, scheduledDay?}}] }
 *  users/accounts/{id}/fundingSources { fundingSources[{fundingSourceId, type, accountSuffix, name}] }
 *
 * Amounts arrive as strings ("219.73"). Transactions are not in any JSON endpoint; they come from
 * the CSV export (see CsvImporter).
 */
object LiveExtractor {

    data class Result(
        val summary: AccountSummary = AccountSummary(),
        val statements: List<Statement> = emptyList(),
        val savingsBalance: Double? = null,
        val savingsApy: Double? = null,
        val savingsHistory: List<Pair<Long, Double>> = emptyList(),
        val savingsTx: List<SavingsTx> = emptyList(),
        /** null = this response doesn't describe installments; empty = account has none. */
        val installments: List<InstallmentPlan>? = null,
        val savingsInterestYtd: Double? = null,
        val savingsInterestTotal: Double? = null,
        /** null = this response doesn't describe them. */
        val bankAccounts: List<BankAccount>? = null,
        val scheduledPayments: List<ScheduledPayment>? = null,
    )

    private const val PREFIX = "/ccs/v1/web/"

    /** Returns null when the response isn't one we use (it is still kept in the Data Inspector). */
    fun extract(url: String, body: String): Result? {
        val path = runCatching { java.net.URI(url).path }.getOrNull()?.substringAfter(PREFIX, "")?.trimEnd('/') ?: return null
        val json = runCatching { JSONObject(body.trim()) }.getOrNull() ?: return null
        val seg = path.split('/')
        return when {
            path == "users/accounts" -> accountList(json)
            seg.size == 3 && seg[0] == "users" && seg[1] == "accounts" -> creditAccount(json)
            seg.size == 4 && seg[0] == "users" && seg[3] == "statements" -> creditStatements(json)
            seg.size == 4 && seg[0] == "users" && seg[3] == "payments" -> scheduledPayments(json)
            seg.size == 4 && seg[0] == "users" && seg[3] == "fundingSources" -> fundingSources(json)
            seg.size == 4 && seg[0] == "savings" && seg[1] == "users" && seg[2] == "accounts" -> savingsAccount(json)
            seg.size == 5 && seg[0] == "savings" && seg[4] == "documents" -> savingsStatements(json)
            else -> null
        }
    }

    private fun accountList(o: JSONObject): Result? {
        val first = o.optJSONObject("userInfo")?.optString("firstName")?.takeIf { it.isNotBlank() } ?: return null
        return Result(summary = AccountSummary(holderName = first))
    }

    private fun creditAccount(o: JSONObject): Result? {
        val d = o.optJSONObject("accountDetails") ?: return null
        // Same definitions card.apple.com's Balance Details uses:
        //   Card Balance  = adjustedBalance (falls back to currentBalance) + pendingPurchases
        //   Total Balance = currentBalance + pendingPurchases   (installments are already inside it)
        val pending = money(d, "pendingPurchases") ?: 0.0
        val current = money(d, "currentBalance")
        val adjusted = money(d, "adjustedBalance") ?: current
        val installment = money(d, "installmentBalance")
        return Result(installments = installmentPlans(o.optJSONArray("installmentPlans")), summary = AccountSummary(
            cardBalance = adjusted?.let { it + pending },
            availableCredit = money(d, "availableCredit"),
            creditLimit = money(d, "creditLimit"),
            remainingStatementBalance = money(d, "remainingBalanceDue"),
            installmentBalance = installment ?: 0.0,
            totalBalance = current?.let { it + pending },
            minimumPayment = money(d, "remainingMinDue"),
            paymentDueEpoch = d.optString("paymentDueDate").takeIf { it.isNotBlank() }?.let { parseDate(it) },
            cyclePurchases = money(d, "purchases"),
            pendingPurchases = money(d, "pendingPurchases"),
            cyclePaymentsAndCredits = money(d, "paymentsAndCredits"),
            rewardsBalance = money(d, "rewardsBalance"),
            autoPay = o.optJSONObject("paymentSummary")?.takeIf { it.has("autoPay") }?.optBoolean("autoPay"),
            apr = money(d, "purchaseAPR")?.let { if (it < 1) it * 100 else it },
        ))
    }

    private fun installmentPlans(arr: JSONArray?): List<InstallmentPlan> {
        if (arr == null) return emptyList()
        return objects(arr).mapNotNull { p ->
            val total = money(p, "totalAmount") ?: return@mapNotNull null
            val summary = p.optJSONObject("summary")
            val product = p.optJSONObject("product")
            val merchantObj = p.optJSONObject("merchant")
            val merchant = merchantObj?.optString("name")?.takeIf { it.isNotBlank() }
            val location = merchantObj?.let { m ->
                listOf(m.optString("city"), m.optString("state")).filter { it.isNotBlank() }
                    .joinToString(", ") { if (it.length > 2) it.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } } else it }
            }?.takeIf { it.isNotBlank() }
            // Daily Cash earned on the purchase ("3% on RetailPurchase", state earned).
            val rewards = p.optJSONArray("rewards")?.let { objects(it) }.orEmpty()
            val cash = rewards.mapNotNull { money(it, "amount") }.takeIf { it.isNotEmpty() }?.sum()
            val cashPct = rewards.firstOrNull { it.optString("eligibleValueUnit").equals("PERCENT", true) }
                ?.let { moneyOf(it.opt("eligibleValue"))?.toInt() }
            // Payment schedule: one entry per month with the original amount, what's still due and what's paid.
            val schedule = p.optJSONArray("payments")?.let { pays ->
                objects(pays).mapNotNull { x ->
                    val due = parseDate(x.optString("dueDate")) ?: return@mapNotNull null
                    val amount = money(x, "originalAmountDue") ?: money(x, "amountDue") ?: return@mapNotNull null
                    InstallmentPayment(due, amount, money(x, "amountPaid") ?: 0.0,
                        x.optString("statementDate").takeIf { it.isNotBlank() }?.let { parseDate(it) })
                }.sortedBy { it.dueEpoch }
            }.orEmpty()
            val nextDue = schedule.firstOrNull { !it.isPaid }?.dueEpoch
                ?: summary?.optString("minimumDueDate")?.takeIf { it.isNotBlank() }?.let { parseDate(it) }
            // The real monthly payment: the usual scheduled amount (not minimumDue, which is $0 once this month is paid).
            val months = if (p.has("duration")) p.optInt("duration") else null
            val monthly = schedule.groupingBy { Math.round(it.amount * 100) }.eachCount().maxByOrNull { it.value }?.key?.let { it / 100.0 }
                ?: months?.takeIf { it > 0 }?.let { Math.round(total / it * 100) / 100.0 }
            InstallmentPlan(
                id = p.optString("identifier").ifEmpty { p.optString("transactionReferenceIdentifier") },
                name = product?.optString("model")?.takeIf { it.isNotBlank() } ?: merchant ?: "Installment",
                merchant = merchant,
                state = p.optString("state"),
                total = total,
                remaining = summary?.let { money(it, "currentBalance") },
                monthly = monthly,
                dueNow = summary?.let { money(it, "minimumDue") },
                aprPercent = moneyOf(p.opt("apr"))?.let { if (it < 1) it * 100 else it },
                schedule = schedule,
                paidToDate = summary?.let { money(it, "paymentsToDateAmount") },
                months = months,
                startEpoch = summary?.optString("startDate")?.takeIf { it.isNotBlank() }?.let { parseDate(it) },
                endEpoch = summary?.let { (it.optString("currentEndDate").ifBlank { it.optString("originalEndDate") }) }?.takeIf { it.isNotBlank() }?.let { parseDate(it) },
                nextDueEpoch = nextDue,
                imageUrl = product?.optJSONObject("icon")?.let { ic -> ic.optString("3x").ifBlank { ic.optString("2x") } }
                    ?.takeIf { it.startsWith("https://") },
                merchantLocation = location,
                dailyCash = cash,
                dailyCashPercent = cashPct,
            )
        }
    }

    private fun creditStatements(o: JSONObject): Result? {
        val arr = o.optJSONArray("statements") ?: return null
        val list = objects(arr).mapNotNull { s ->
            val bal = money(s, "statementBalance") ?: return@mapNotNull null
            val closing = date(s.optString("closingDate")) ?: return@mapNotNull null
            Statement(
                year = closing.year, month = closing.monthValue, balance = bal,
                minimumDue = money(s, "minimumDue"),
                purchases = money(s, "purchases"),
                paymentsAndCredits = money(s, "paymentsAndCredits"),
                rewardsEarned = money(s, "rewardsEarned"),
                dueEpoch = s.optString("paymentDueDate").takeIf { it.isNotBlank() }?.let { parseDate(it) },
                openingDay = date(s.optString("openingDate"))?.toString(),
                closingDay = closing.toString(),
            )
        }
        val latest = list.maxByOrNull { it.closingDay ?: "" }
        return Result(
            summary = AccountSummary(statementBalance = latest?.balance),
            statements = list,
        )
    }

    private fun savingsAccount(o: JSONObject): Result? {
        val d = o.optJSONObject("accountDetails") ?: return null
        val bal = money(d, "currentBalance") ?: money(d, "availableBalance") ?: return null
        val apy = money(d, "apy")?.let { if (it < 0.2) it * 100 else it }
        return Result(savingsBalance = bal, savingsApy = apy,
            savingsInterestYtd = money(d, "interestYTD"), savingsInterestTotal = money(d, "interestTotal"))
    }

    private fun savingsStatements(o: JSONObject): Result? {
        val arr = o.optJSONArray("statements") ?: return null
        val zone = ZoneId.systemDefault()
        val history = mutableListOf<Pair<Long, Double>>()
        val tx = mutableListOf<SavingsTx>()
        objects(arr).forEach { s ->
            val closing = date(s.optString("closingDate")) ?: return@forEach
            val ms = closing.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            money(s, "closingBalance")?.let { history += ms to it }
            money(s, "totalDailyCashDeposits")?.takeIf { it > 0 }?.let {
                tx += SavingsTx(ms, "Apple Card", "Daily Cash · ${closing.month.name.lowercase().replaceFirstChar { c -> c.uppercase() }}", it)
            }
            money(s, "interestEarned")?.takeIf { it > 0 }?.let { tx += SavingsTx(ms, "Interest Paid", "Added to Balance", it) }
        }
        return Result(savingsHistory = history.sortedBy { it.first }, savingsTx = tx)
    }

    private fun bank(f: JSONObject?): BankAccount? {
        if (f == null) return null
        val id = f.optString("fundingSourceId").ifBlank { return null }
        return BankAccount(id, f.optString("name").ifBlank { "Bank Account" }, f.optString("accountSuffix"), f.optString("type"))
    }

    private fun fundingSources(o: JSONObject): Result? {
        val arr = o.optJSONArray("fundingSources") ?: return null
        return Result(bankAccounts = objects(arr).mapNotNull { bank(it) })
    }

    /** Scheduled (not yet posted) payments, including autopay. Posted payments come with the transactions. */
    private fun scheduledPayments(o: JSONObject): Result? {
        val arr = o.optJSONArray("payments") ?: return null
        val list = objects(arr).mapNotNull { p ->
            val d = p.optJSONObject("paymentDetails") ?: return@mapNotNull null
            val state = p.optString("state")
            if (state.isNotBlank() && !state.equals("scheduled", true)) return@mapNotNull null
            ScheduledPayment(
                id = p.optString("paymentReferenceIdentifier").ifBlank { p.optString("paymentIdentifier") }.ifBlank { p.optString("clientReferenceIdentifier") },
                state = state.ifBlank { "scheduled" },
                frequency = PayFrequency.of(d.optString("frequency")),
                preset = PayPreset.of(d.optString("preset")),
                amount = money(d, "amount"),
                scheduledEpoch = d.optString("scheduledDate").takeIf { it.isNotBlank() }?.let { parseDate(it) },
                scheduledDay = if (d.has("scheduledDay")) d.optInt("scheduledDay") else null,
                bank = bank(p.optJSONObject("fundingSource")),
            )
        }
        return Result(scheduledPayments = list)
    }

    // ---- helpers ------------------------------------------------------------------------------

    private fun objects(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    private fun money(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        return moneyOf(o.opt(key))
    }

    fun moneyOf(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> CsvImporter.parseMoney(v)
        is JSONObject -> moneyOf(v.opt("amount") ?: v.opt("value"))
        else -> null
    }

    private fun date(s: String?): LocalDate? {
        if (s.isNullOrBlank()) return null
        return parseDate(s)?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
    }

    private val compactOffset = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]xx")

    /** Accepts "2026-12-31", ISO-8601 with or without zone, and "…-0500" offsets. */
    fun parseDate(v: Any?): Long? = when (v) {
        is Number -> v.toLong().let { if (it < 100_000_000_000L) it * 1000 else it }
        is String -> {
            val s = v.trim()
            runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(s, compactOffset).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { ZonedDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
                // date-only: noon local time, so the calendar day never shifts
                ?: runCatching { LocalDate.parse(s.take(10)).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        }
        else -> null
    }
}
