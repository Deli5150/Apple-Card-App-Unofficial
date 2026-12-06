package dev.cardwallet.applecard.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * card.apple.com has no public API. While you are signed in inside the app, the page's own JSON
 * responses (from servicing-api-card.apple.com) are handed to this class, which pulls out the
 * figures it recognises. It is deliberately tolerant: it searches by key name rather than relying
 * on one exact schema, so small changes on Apple's side don't break it. Everything it saw is
 * also kept verbatim for the Data Inspector screen.
 */
object LiveExtractor {

    data class Result(
        val summary: AccountSummary = AccountSummary(),
        val transactions: List<Transaction> = emptyList(),
        val statements: List<Statement> = emptyList(),
        val savingsBalance: Double? = null,
        val savingsApy: Double? = null,
        val savingsTx: List<SavingsTx> = emptyList(),
    )

    fun extract(url: String, body: String): Result? {
        val root: Any = runCatching {
            val t = body.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
        }.getOrNull() ?: return null
        val u = url.lowercase()
        val isSavings = "savings" in u
        val isStatements = "statement" in u

        val leaves = mutableListOf<Pair<List<String>, Any>>()
        walk(root, emptyList(), leaves)

        var summary = AccountSummary()
        var savingsBalance: Double? = null
        var savingsApy: Double? = null
        if (isSavings) {
            savingsBalance = firstMoney(leaves, "currentbalance", "availablebalance", "accountbalance", "balance")
            savingsApy = firstNumber(leaves, "apy", "annualpercentageyield", "interestrate", "rate")
                ?.let { if (it < 0.2) it * 100 else it }
        } else {
            summary = AccountSummary(
                cardBalance = firstMoney(leaves, "currentbalance", "cardbalance", "accountbalance", "balance"),
                availableCredit = firstMoney(leaves, "availablecredit", "availabletospend", "availablebalance"),
                creditLimit = firstMoney(leaves, "creditlimit", "totalcreditlimit", "creditline"),
                statementBalance = firstMoney(leaves, "statementbalance", "laststatementbalance", "previousstatementbalance"),
                remainingStatementBalance = firstMoney(leaves, "remainingstatementbalance", "remainingbalance", "remainingstatementamount"),
                installmentBalance = firstMoney(leaves, "installmentbalance", "planbalance", "totalinstallmentbalance"),
                totalBalance = firstMoney(leaves, "totalbalance"),
                minimumPayment = firstMoney(leaves, "minimumpayment", "minimumpaymentdue", "minimumpaymentamount", "minimumdue"),
                paymentDueEpoch = leaves.firstOrNull { (p, _) -> p.last().lowercase() in setOf("paymentduedate", "duedate", "nextpaymentduedate") }
                    ?.second?.let { parseDate(it) },
                lastFour = leaves.firstOrNull { (p, v) ->
                    p.last().lowercase() in setOf("lastfour", "last4", "lastfourdigits", "suffix", "fpansuffix", "dpansuffix") &&
                        v.toString().matches(Regex("\\d{4}"))
                }?.second?.toString(),
                holderName = leaves.firstOrNull { (p, _) -> p.last().lowercase() in setOf("firstname", "givenname") }?.second?.toString(),
            )
        }

        val txArrays = mutableListOf<JSONArray>()
        findObjectArrays(root, txArrays)
        val transactions = mutableListOf<Transaction>()
        val statements = mutableListOf<Statement>()
        val savingsTx = mutableListOf<SavingsTx>()
        for (arr in txArrays) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                when {
                    isStatements || looksLikeStatement(o) -> toStatement(o)?.let(statements::add)
                    isSavings -> toSavingsTx(o)?.let(savingsTx::add)
                    else -> toTransaction(o)?.let(transactions::add)
                }
            }
        }
        val r = Result(summary, transactions, statements, savingsBalance, savingsApy, savingsTx)
        val empty = r.summary == AccountSummary() && transactions.isEmpty() && statements.isEmpty() &&
            savingsBalance == null && savingsTx.isEmpty()
        return if (empty) null else r
    }

    // ---- tree helpers -------------------------------------------------------------------

    private fun walk(node: Any?, path: List<String>, out: MutableList<Pair<List<String>, Any>>) {
        when (node) {
            is JSONObject -> {
                // money objects like {"amount":"12.30","currencyCode":"USD"} are leaves
                if (path.isNotEmpty() && moneyOf(node) != null) { out += path to node; return }
                node.keys().forEach { k -> walk(node.opt(k), path + k, out) }
            }
            is JSONArray -> {} // arrays are handled separately (lists of transactions etc.)
            null, JSONObject.NULL -> {}
            else -> if (path.isNotEmpty()) out += path to node
        }
    }

    private fun findObjectArrays(node: Any?, out: MutableList<JSONArray>) {
        when (node) {
            is JSONObject -> node.keys().forEach { findObjectArrays(node.opt(it), out) }
            is JSONArray -> {
                if (node.length() > 0 && node.opt(0) is JSONObject) out += node
                for (i in 0 until node.length()) {
                    val c = node.opt(i)
                    if (c is JSONObject) c.keys().forEach { k -> val v = c.opt(k); if (v is JSONArray || v is JSONObject) findObjectArrays(v, out) }
                }
            }
        }
    }

    private fun firstMoney(leaves: List<Pair<List<String>, Any>>, vararg keys: String): Double? {
        for (k in keys) {
            val hit = leaves.firstOrNull { (p, _) -> p.last().lowercase() == k } ?: continue
            moneyOf(hit.second)?.let { return it }
        }
        return null
    }

    private fun firstNumber(leaves: List<Pair<List<String>, Any>>, vararg keys: String): Double? {
        for (k in keys) {
            val hit = leaves.firstOrNull { (p, _) -> p.last().lowercase() == k } ?: continue
            moneyOf(hit.second)?.let { return it }
        }
        return null
    }

    fun moneyOf(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> CsvImporter.parseMoney(v)
        is JSONObject -> {
            val inner = listOf("amount", "value", "decimalValue", "amountValue").firstNotNullOfOrNull { k -> if (v.has(k)) v.opt(k) else null }
            val looksMoney = v.has("currency") || v.has("currencyCode") || v.length() <= 3
            if (inner != null && looksMoney && inner !is JSONObject) moneyOf(inner) else null
        }
        else -> null
    }

    fun parseDate(v: Any?): Long? = when (v) {
        is Number -> v.toLong().let { if (it < 100_000_000_000L) it * 1000 else it } // seconds vs millis
        is String -> {
            val s = v.trim()
            s.toLongOrNull()?.let { parseDate(it) }
                ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { ZonedDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
                ?: runCatching { LocalDate.parse(s.take(10)).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
                ?: CsvImporter.parseDate(s)?.atTime(12, 0)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        }
        else -> null
    }

    private fun JSONObject.firstOf(vararg keys: String): Any? {
        for (k in keys) {
            val hit = keys().asSequence().firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
            val v = opt(hit)
            if (v != null && v != JSONObject.NULL && v.toString().isNotBlank()) return v
        }
        return null
    }

    private fun nameOf(v: Any?): String? = when (v) {
        is JSONObject -> v.firstOf("displayName", "name", "rawName", "merchantName")?.toString()
        null -> null
        else -> v.toString()
    }

    private val dateKeys = arrayOf("transactionDate", "date", "postedDate", "transactionTime", "authorizationDate", "timestamp", "createdDate", "transactionTimestamp", "postDate")
    private val amountKeys = arrayOf("amount", "transactionAmount", "billingAmount", "value", "totalAmount")

    private fun toTransaction(o: JSONObject): Transaction? {
        val amountRaw = moneyOf(o.firstOf(*amountKeys)) ?: return null
        val t = parseDate(o.firstOf(*dateKeys)) ?: return null
        val merchant = nameOf(o.firstOf("merchant", "merchantName", "displayName", "name", "description", "rawDescription"))
            ?.trim()?.ifEmpty { null } ?: return null
        val typeRaw = o.firstOf("type", "transactionType", "category", "kind")?.toString()?.lowercase().orEmpty()
        val statusRaw = o.firstOf("status", "transactionStatus", "state")?.toString()?.lowercase().orEmpty()
        val creditFlag = o.firstOf("creditDebitIndicator", "direction", "isCredit")?.toString()?.lowercase()
        val type = when {
            "payment" in typeRaw -> TxType.PAYMENT
            "refund" in typeRaw || "return" in typeRaw -> TxType.REFUND
            "installment" in typeRaw -> TxType.INSTALLMENT
            "interest" in typeRaw -> TxType.INTEREST
            "adjust" in typeRaw -> TxType.ADJUSTMENT
            "fee" in typeRaw -> TxType.FEE
            "credit" in typeRaw -> TxType.CREDIT
            else -> TxType.PURCHASE
        }
        // Normalise sign: charges positive, payments/credits negative.
        val isCredit = type in setOf(TxType.PAYMENT, TxType.REFUND, TxType.CREDIT, TxType.ADJUSTMENT) ||
            creditFlag == "credit" || creditFlag == "true"
        val amount = if (isCredit) -kotlin.math.abs(amountRaw) else kotlin.math.abs(amountRaw)
        val methodRaw = o.firstOf("paymentMethod", "entryMode", "presentmentType", "transactionMethod", "method")?.toString()?.lowercase().orEmpty()
        val method = when {
            "apple pay" in methodRaw || "applepay" in methodRaw || "contactless" in methodRaw || "inapp" in methodRaw -> PayMethod.APPLE_PAY
            "card number" in methodRaw || "manual" in methodRaw || "ecommerce" in methodRaw || "cardnotpresent" in methodRaw -> PayMethod.CARD_NUMBER
            "physical" in methodRaw || "chip" in methodRaw || "swipe" in methodRaw || "magstripe" in methodRaw -> PayMethod.PHYSICAL
            type == TxType.INSTALLMENT -> PayMethod.INSTALLMENTS
            else -> PayMethod.UNKNOWN
        }
        val rewardPct = moneyOf(o.firstOf("rewardsRate", "dailyCashPercentage", "rewardPercentage", "cashbackRate"))
            ?.let { if (it < 1) (it * 100).toInt() else it.toInt() }
            ?: when (method) { PayMethod.APPLE_PAY -> 2; PayMethod.CARD_NUMBER, PayMethod.PHYSICAL -> 1; else -> null }
                ?.takeIf { type == TxType.PURCHASE }
        val id = o.firstOf("transactionId", "id", "identifier", "uuid")?.toString() ?: "live-$t-${merchant.hashCode()}-$amount"
        return Transaction(
            id = "live-$id",
            epochMillis = t,
            merchant = merchant,
            description = o.firstOf("description", "rawDescription")?.toString() ?: merchant,
            amount = amount,
            type = type,
            category = if (type == TxType.PURCHASE || type == TxType.INSTALLMENT)
                Category.fromApple(o.firstOf("merchantCategory", "category", "mcc", "industryCategory")?.toString()) else Category.OTHER,
            pending = "pending" in statusRaw || "authoriz" in statusRaw,
            method = method,
            cashPercent = rewardPct,
            location = o.firstOf("city", "location", "merchantCity")?.let { nameOf(it) },
            source = "live",
        )
    }

    private fun looksLikeStatement(o: JSONObject): Boolean =
        o.keys().asSequence().any { it.lowercase().contains("statementbalance") || it.lowercase() == "statementid" }

    private fun toStatement(o: JSONObject): Statement? {
        val bal = moneyOf(o.firstOf("statementBalance", "balance", "closingBalance", "newBalance", "amount")) ?: return null
        val t = parseDate(o.firstOf("statementDate", "closingDate", "endDate", "periodEnd", "date", "cycleEndDate")) ?: return null
        val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
        return Statement(d.year, d.monthValue, bal)
    }

    private fun toSavingsTx(o: JSONObject): SavingsTx? {
        val amt = moneyOf(o.firstOf(*amountKeys)) ?: return null
        val t = parseDate(o.firstOf(*dateKeys)) ?: return null
        val title = nameOf(o.firstOf("displayName", "description", "name", "counterparty", "type")) ?: "Transaction"
        val sub = o.firstOf("type", "transactionType", "subtitle")?.toString().orEmpty()
        return SavingsTx(t, title, sub, amt)
    }
}
