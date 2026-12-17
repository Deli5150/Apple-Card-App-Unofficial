package dev.cardwallet.applecard.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How a card transaction was made — drives the Daily Cash percentage shown in the UI. */
enum class PayMethod(val label: String) {
    APPLE_PAY("Apple Pay"),
    CARD_NUMBER("Card Number Used"),
    PHYSICAL("Physical Card"),
    INSTALLMENTS("Apple Card Monthly Installments"),
    UNKNOWN("");
}

enum class TxType { PURCHASE, PAYMENT, REFUND, CREDIT, ADJUSTMENT, INSTALLMENT, INTEREST, FEE, DAILY_CASH }

/** Wallet-style spending categories (what the Activity screen groups by). */
enum class Category(val label: String, val argb: Long) {
    SHOPPING("Shopping", 0xFFFFC21A),
    FOOD("Food & Drinks", 0xFFF08A3C),
    ENTERTAINMENT("Entertainment", 0xFFE264C9),
    SERVICES("Services", 0xFF8E63E8),
    TRANSPORTATION("Transportation", 0xFF3D8BFD),
    HEALTH("Health", 0xFFEF4E5A),
    TRAVEL("Travel", 0xFF34C759),
    OTHER("Other", 0xFF8E8E93);

    companion object {
        /** Maps the categories Apple uses in its CSV/JSON export onto Wallet's groups. */
        fun fromApple(raw: String?): Category {
            val s = raw?.lowercase()?.trim() ?: return OTHER
            return when {
                s.isEmpty() -> OTHER
                listOf("restaurant", "food", "grocer", "drink", "dining", "coffee").any { it in s } -> FOOD
                listOf("entertain", "game", "music", "movie", "stream").any { it in s } -> ENTERTAINMENT
                listOf("transport", "gas", "fuel", "parking", "toll", "transit", "auto", "charging", "ev ").any { it in s } -> TRANSPORTATION
                listOf("medical", "health", "pharm", "fitness", "doctor").any { it in s } -> HEALTH
                listOf("travel", "airline", "hotel", "lodging", "car rental").any { it in s } -> TRAVEL
                listOf("service", "utilit", "insurance", "telecom", "subscription", "education").any { it in s } -> SERVICES
                listOf("shop", "merchandise", "retail", "electronics", "clothing", "department").any { it in s } -> SHOPPING
                else -> OTHER
            }
        }
    }
}

data class Transaction(
    val id: String,
    val epochMillis: Long,
    val merchant: String,
    val description: String = merchant,
    /** Positive = money spent (charge). Negative = money returned to the card (payment, refund, credit). */
    val amount: Double,
    val type: TxType = TxType.PURCHASE,
    val category: Category = Category.OTHER,
    val pending: Boolean = false,
    val method: PayMethod = PayMethod.UNKNOWN,
    /** Daily Cash percent, e.g. 1, 2 or 3; null when unknown. */
    val cashPercent: Int? = null,
    val location: String? = null,
    val source: String = "unknown",
) {
    val date: LocalDate by lazy(LazyThreadSafetyMode.NONE) { Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate() }
    val isSpend: Boolean get() = amount > 0 && type in setOf(TxType.PURCHASE, TxType.INSTALLMENT)
    val dailyCash: Double get() = if (isSpend && cashPercent != null) amount * cashPercent / 100.0 else 0.0

    fun toJson() = JSONObject().apply {
        put("id", id); put("t", epochMillis); put("m", merchant); put("d", description)
        put("a", amount); put("type", type.name); put("c", category.name); put("p", pending)
        put("method", method.name); cashPercent?.let { put("cash", it) }; location?.let { put("loc", it) }
        put("src", source)
    }

    companion object {
        fun fromJson(o: JSONObject) = Transaction(
            id = o.getString("id"),
            epochMillis = o.getLong("t"),
            merchant = o.optString("m"),
            description = o.optString("d", o.optString("m")),
            amount = o.getDouble("a"),
            type = runCatching { TxType.valueOf(o.optString("type")) }.getOrDefault(TxType.PURCHASE),
            category = runCatching { Category.valueOf(o.optString("c")) }.getOrDefault(Category.OTHER),
            pending = o.optBoolean("p"),
            method = runCatching { PayMethod.valueOf(o.optString("method")) }.getOrDefault(PayMethod.UNKNOWN),
            cashPercent = if (o.has("cash")) o.getInt("cash") else null,
            location = o.optString("loc").ifEmpty { null },
            source = o.optString("src", "unknown"),
        )
    }
}

data class Statement(
    val year: Int,
    val month: Int,
    val balance: Double,
    val minimumDue: Double? = null,
    val purchases: Double? = null,
    val paymentsAndCredits: Double? = null,
    val rewardsEarned: Double? = null,
    val dueEpoch: Long? = null,
    /** ISO dates (yyyy-MM-dd) of the statement period, when known. */
    val openingDay: String? = null,
    val closingDay: String? = null,
) {
    fun toJson() = JSONObject().put("y", year).put("m", month).put("b", balance).apply {
        minimumDue?.let { put("min", it) }; purchases?.let { put("pur", it) }
        paymentsAndCredits?.let { put("pc", it) }; rewardsEarned?.let { put("rw", it) }
        dueEpoch?.let { put("due", it) }; openingDay?.let { put("od", it) }; closingDay?.let { put("cd", it) }
    }
    companion object {
        private fun JSONObject.d(k: String) = if (has(k)) getDouble(k) else null
        fun fromJson(o: JSONObject) = Statement(
            o.getInt("y"), o.getInt("m"), o.getDouble("b"), o.d("min"), o.d("pur"), o.d("pc"), o.d("rw"),
            if (o.has("due")) o.getLong("due") else null, o.optString("od").ifEmpty { null }, o.optString("cd").ifEmpty { null },
        )
    }
}

data class SavingsTx(val epochMillis: Long, val title: String, val subtitle: String, val amount: Double) {
    fun toJson() = JSONObject().put("t", epochMillis).put("ti", title).put("s", subtitle).put("a", amount)
    companion object {
        fun fromJson(o: JSONObject) = SavingsTx(o.getLong("t"), o.optString("ti"), o.optString("s"), o.getDouble("a"))
    }
}

data class Savings(
    val balance: Double,
    val apy: Double?,
    /** Interest paid this calendar year and since the account opened, as Apple reports them. */
    val interestYtd: Double? = null,
    val interestTotal: Double? = null,
    /** (epochMillis, balance) points for the chart. */
    val history: List<Pair<Long, Double>>,
    val transactions: List<SavingsTx>,
) {
    fun toJson() = JSONObject().apply {
        put("b", balance); apy?.let { put("apy", it) }
        interestYtd?.let { put("iy", it) }; interestTotal?.let { put("it", it) }
        put("h", JSONArray().apply { history.forEach { put(JSONArray().put(it.first).put(it.second)) } })
        put("tx", JSONArray().apply { transactions.forEach { put(it.toJson()) } })
    }
    companion object {
        fun fromJson(o: JSONObject): Savings {
            val h = o.optJSONArray("h") ?: JSONArray()
            val tx = o.optJSONArray("tx") ?: JSONArray()
            return Savings(
                balance = o.getDouble("b"),
                apy = if (o.has("apy")) o.getDouble("apy") else null,
                interestYtd = if (o.has("iy")) o.getDouble("iy") else null,
                interestTotal = if (o.has("it")) o.getDouble("it") else null,
                history = (0 until h.length()).map { h.getJSONArray(it).let { p -> p.getLong(0) to p.getDouble(1) } },
                transactions = (0 until tx.length()).map { SavingsTx.fromJson(tx.getJSONObject(it)) },
            )
        }
    }
}

/** Account-level figures. Any of them may be unknown until a sync supplies it. */
data class AccountSummary(
    val cardBalance: Double? = null,
    val availableCredit: Double? = null,
    val creditLimit: Double? = null,
    val statementBalance: Double? = null,
    val remainingStatementBalance: Double? = null,
    val installmentBalance: Double? = null,
    val totalBalance: Double? = null,
    val minimumPayment: Double? = null,
    val paymentDueEpoch: Long? = null,
    val lastFour: String? = null,
    val holderName: String? = null,
    /** Current statement cycle, straight from the account. */
    val cyclePurchases: Double? = null,
    val pendingPurchases: Double? = null,
    val cyclePaymentsAndCredits: Double? = null,
    val rewardsBalance: Double? = null,
    val autoPay: Boolean? = null,
    /** The card's purchase APR, in percent (e.g. 25.74). */
    val apr: Double? = null,
) {
    fun merge(o: AccountSummary) = AccountSummary(
        cardBalance = o.cardBalance ?: cardBalance,
        availableCredit = o.availableCredit ?: availableCredit,
        creditLimit = o.creditLimit ?: creditLimit,
        statementBalance = o.statementBalance ?: statementBalance,
        remainingStatementBalance = o.remainingStatementBalance ?: remainingStatementBalance,
        installmentBalance = o.installmentBalance ?: installmentBalance,
        totalBalance = o.totalBalance ?: totalBalance,
        minimumPayment = o.minimumPayment ?: minimumPayment,
        paymentDueEpoch = o.paymentDueEpoch ?: paymentDueEpoch,
        lastFour = o.lastFour ?: lastFour,
        holderName = o.holderName ?: holderName,
        cyclePurchases = o.cyclePurchases ?: cyclePurchases,
        pendingPurchases = o.pendingPurchases ?: pendingPurchases,
        cyclePaymentsAndCredits = o.cyclePaymentsAndCredits ?: cyclePaymentsAndCredits,
        rewardsBalance = o.rewardsBalance ?: rewardsBalance,
        autoPay = o.autoPay ?: autoPay,
        apr = o.apr ?: apr,
    )

    fun toJson() = JSONObject().apply {
        cardBalance?.let { put("cb", it) }; availableCredit?.let { put("ac", it) }; creditLimit?.let { put("cl", it) }
        statementBalance?.let { put("sb", it) }; remainingStatementBalance?.let { put("rsb", it) }
        installmentBalance?.let { put("ib", it) }; totalBalance?.let { put("tb", it) }
        minimumPayment?.let { put("mp", it) }; paymentDueEpoch?.let { put("due", it) }
        lastFour?.let { put("l4", it) }; holderName?.let { put("name", it) }
        cyclePurchases?.let { put("cp", it) }; pendingPurchases?.let { put("pp", it) }
        cyclePaymentsAndCredits?.let { put("cpc", it) }; rewardsBalance?.let { put("rb", it) }; autoPay?.let { put("ap", it) }
        apr?.let { put("apr", it) }
    }

    companion object {
        private fun JSONObject.d(k: String) = if (has(k)) getDouble(k) else null
        fun fromJson(o: JSONObject) = AccountSummary(
            o.d("cb"), o.d("ac"), o.d("cl"), o.d("sb"), o.d("rsb"), o.d("ib"), o.d("tb"), o.d("mp"),
            if (o.has("due")) o.getLong("due") else null,
            o.optString("l4").ifEmpty { null }, o.optString("name").ifEmpty { null },
            o.d("cp"), o.d("pp"), o.d("cpc"), o.d("rb"), if (o.has("ap")) o.getBoolean("ap") else null,
            o.d("apr"),
        )
    }
}

/** One month of an installment plan's payment schedule. */
data class InstallmentPayment(
    val dueEpoch: Long,
    val amount: Double,
    val paid: Double,
    /** When this month's installment was billed to a statement (null = not known). */
    val statementEpoch: Long? = null,
) {
    val isPaid: Boolean get() = paid >= amount - 0.005
    fun billed(now: Long = System.currentTimeMillis()): Boolean = (statementEpoch ?: dueEpoch) <= now
    fun toJson() = JSONObject().put("due", dueEpoch).put("a", amount).put("p", paid).apply { statementEpoch?.let { put("st", it) } }
    companion object {
        fun fromJson(o: JSONObject) = InstallmentPayment(
            o.getLong("due"), o.getDouble("a"), o.optDouble("p", 0.0), if (o.has("st")) o.getLong("st") else null,
        )
    }
}

/** An Apple Card Monthly Installments plan (from the account's installmentPlans). */
data class InstallmentPlan(
    val id: String,
    val name: String,
    val merchant: String?,
    val state: String,
    val total: Double,
    val remaining: Double?,
    val monthly: Double?,
    val paidToDate: Double?,
    val months: Int?,
    val startEpoch: Long?,
    val endEpoch: Long?,
    val nextDueEpoch: Long?,
    /** Product picture from Apple's own data (e.g. the Mac mini), when provided. */
    val imageUrl: String? = null,
    /** Still owed for the current month (0 once this month's installment is paid). */
    val dueNow: Double? = null,
    val aprPercent: Double? = null,
    val schedule: List<InstallmentPayment> = emptyList(),
    /** Where it was bought, e.g. "Cupertino, CA". */
    val merchantLocation: String? = null,
    /** Daily Cash earned on the purchase and its rate (e.g. 23.97 at 3%). */
    val dailyCash: Double? = null,
    val dailyCashPercent: Int? = null,
) {
    val active: Boolean get() = state.equals("active", true) || state.equals("initiated", true)

    fun toJson() = JSONObject().put("id", id).put("n", name).put("st", state).put("t", total).apply {
        merchant?.let { put("m", it) }; remaining?.let { put("r", it) }; monthly?.let { put("mo", it) }
        paidToDate?.let { put("p", it) }; months?.let { put("d", it) }; startEpoch?.let { put("s", it) }
        endEpoch?.let { put("e", it) }; nextDueEpoch?.let { put("nd", it) }; imageUrl?.let { put("img", it) }
        dueNow?.let { put("dn", it) }; aprPercent?.let { put("apr", it) }
        put("sch", JSONArray().apply { schedule.forEach { put(it.toJson()) } })
        merchantLocation?.let { put("loc", it) }; dailyCash?.let { put("dc", it) }; dailyCashPercent?.let { put("dcp", it) }
    }
    companion object {
        private fun JSONObject.d(k: String) = if (has(k)) getDouble(k) else null
        private fun JSONObject.l(k: String) = if (has(k)) getLong(k) else null
        fun fromJson(o: JSONObject) = InstallmentPlan(
            o.getString("id"), o.optString("n"), o.optString("m").ifEmpty { null }, o.optString("st"), o.getDouble("t"),
            o.d("r"), o.d("mo"), o.d("p"), if (o.has("d")) o.getInt("d") else null, o.l("s"), o.l("e"), o.l("nd"),
            o.optString("img").ifEmpty { null },
            o.d("dn"), o.d("apr"),
            o.optJSONArray("sch")?.let { a -> (0 until a.length()).map { InstallmentPayment.fromJson(a.getJSONObject(it)) } } ?: emptyList(),
            o.optString("loc").ifEmpty { null }, o.d("dc"), if (o.has("dcp")) o.getInt("dcp") else null,
        )
    }
}

/** A bank account linked for payments (card.apple.com → Settings → Bank Accounts). */
data class BankAccount(val id: String, val name: String, val suffix: String, val type: String) {
    val label: String get() = if (suffix.isNotBlank()) "$name ••$suffix" else name
    fun toJson() = JSONObject().put("id", id).put("n", name).put("s", suffix).put("t", type)
    companion object { fun fromJson(o: JSONObject) = BankAccount(o.getString("id"), o.optString("n"), o.optString("s"), o.optString("t")) }
}

/** How often a scheduled payment repeats, as Apple names it. */
enum class PayFrequency(val api: String, val label: String) {
    NOW("now", "One Time"), ONCE("once", "One Time"), WEEKLY("weekly", "Every Week"), BIWEEKLY("biweekly", "Every Two Weeks"),
    MONTHLY("monthly", "Every Month"), DUE_DATE("paymentDueDate", "On the Due Date");
    val recurring: Boolean get() = this != NOW && this != ONCE
    companion object { fun of(s: String?) = entries.firstOrNull { it.api.equals(s, true) } ?: ONCE }
}

/** What amount a scheduled payment pays. */
enum class PayPreset(val api: String, val label: String) {
    FIXED("fixedAmount", "Fixed Amount"), MINIMUM("minimumDue", "Minimum Payment"),
    STATEMENT("statementBalance", "Statement Balance"), PLAN("paymentPlanAmount", "Payment Plan Amount");
    companion object { fun of(s: String?) = entries.firstOrNull { it.api.equals(s, true) } ?: FIXED }
}

/** A payment waiting to go out (one-time or autopay), from card.apple.com's payments list. */
data class ScheduledPayment(
    val id: String,
    val state: String,
    val frequency: PayFrequency,
    val preset: PayPreset,
    /** Only for fixed amounts; other presets are worked out from the balance when they run. */
    val amount: Double?,
    /** First (or only) date, for one-time, weekly and every-two-weeks payments. */
    val scheduledEpoch: Long?,
    /** Day of the month, for monthly payments. */
    val scheduledDay: Int?,
    val bank: BankAccount?,
) {
    fun toJson() = JSONObject().put("id", id).put("st", state).put("f", frequency.api).put("pr", preset.api).apply {
        amount?.let { put("a", it) }; scheduledEpoch?.let { put("d", it) }; scheduledDay?.let { put("day", it) }
        bank?.let { put("bank", it.toJson()) }
    }
    companion object {
        fun fromJson(o: JSONObject) = ScheduledPayment(
            o.getString("id"), o.optString("st"), PayFrequency.of(o.optString("f")), PayPreset.of(o.optString("pr")),
            if (o.has("a")) o.getDouble("a") else null, if (o.has("d")) o.getLong("d") else null,
            if (o.has("day")) o.getInt("day") else null, o.optJSONObject("bank")?.let { BankAccount.fromJson(it) },
        )
    }
}

enum class DataSource(val label: String) { NONE("Not connected"), CSV("Imported CSV"), LIVE("card.apple.com") }

data class CardData(
    val source: DataSource = DataSource.NONE,
    val summary: AccountSummary = AccountSummary(),
    val transactions: List<Transaction> = emptyList(),
    val statements: List<Statement> = emptyList(),
    val savings: Savings? = null,
    val lastSyncEpoch: Long? = null,
    val installments: List<InstallmentPlan> = emptyList(),
    val bankAccounts: List<BankAccount> = emptyList(),
    val scheduledPayments: List<ScheduledPayment> = emptyList(),
) {
    fun toJson() = JSONObject().apply {
        put("schema", SCHEMA)
        put("source", source.name)
        put("summary", summary.toJson())
        put("tx", JSONArray().apply { transactions.forEach { put(it.toJson()) } })
        put("st", JSONArray().apply { statements.forEach { put(it.toJson()) } })
        savings?.let { put("sav", it.toJson()) }
        lastSyncEpoch?.let { put("sync", it) }
        put("inst", JSONArray().apply { installments.forEach { put(it.toJson()) } })
        put("banks", JSONArray().apply { bankAccounts.forEach { put(it.toJson()) } })
        put("sched", JSONArray().apply { scheduledPayments.forEach { put(it.toJson()) } })
    }

    companion object {
        /** Bump when stored data from older versions can't be trusted any more. */
        const val SCHEMA = 3

        fun fromJson(o: JSONObject): CardData {
            val tx = o.optJSONArray("tx") ?: JSONArray()
            val st = o.optJSONArray("st") ?: JSONArray()
            return CardData(
                source = runCatching { DataSource.valueOf(o.getString("source")) }.getOrDefault(DataSource.NONE),
                summary = o.optJSONObject("summary")?.let { AccountSummary.fromJson(it) } ?: AccountSummary(),
                transactions = (0 until tx.length()).map { Transaction.fromJson(tx.getJSONObject(it)) },
                statements = (0 until st.length()).map { Statement.fromJson(st.getJSONObject(it)) },
                savings = o.optJSONObject("sav")?.let { Savings.fromJson(it) },
                lastSyncEpoch = if (o.has("sync")) o.getLong("sync") else null,
                installments = o.optJSONArray("inst")?.let { a -> (0 until a.length()).map { InstallmentPlan.fromJson(a.getJSONObject(it)) } } ?: emptyList(),
                bankAccounts = o.optJSONArray("banks")?.let { a -> (0 until a.length()).map { BankAccount.fromJson(a.getJSONObject(it)) } } ?: emptyList(),
                scheduledPayments = o.optJSONArray("sched")?.let { a -> (0 until a.length()).map { ScheduledPayment.fromJson(a.getJSONObject(it)) } } ?: emptyList(),
            )
        }
    }
}
