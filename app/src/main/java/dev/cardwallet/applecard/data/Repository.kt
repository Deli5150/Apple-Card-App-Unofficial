package dev.cardwallet.applecard.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A raw JSON response captured from card.apple.com, kept for the Data Inspector. */
data class Capture(val epochMillis: Long, val url: String, val body: String, val recognised: Boolean)

/**
 * Single source of truth. Data lives only in this app's private storage (backups are disabled
 * in the manifest), and nothing is sent anywhere except to card.apple.com by the sign-in WebView.
 */
class Repository(private val context: Context) {
    /** Every read-modify-write of the card data goes through this, so concurrent updates can't overwrite each other. */
    private val writeLock = kotlinx.coroutines.sync.Mutex()

    private val file = File(context.filesDir, "card_data.json")
    private val settingsFile = File(context.filesDir, "settings.json")
    private val reportFile = File(context.filesDir, "sync_report.txt")
    private val sessionFile = File(context.filesDir, "web_session.txt")

    /** Card details the user saved by hand (encrypted, on this phone only). */
    val savedCard = SavedCardStore(context)

    /** Step-by-step result of the last sync (statuses and column names only — no amounts or merchants). */
    private val _report = MutableStateFlow<List<String>>(emptyList())
    val report: StateFlow<List<String>> = _report.asStateFlow()

    /** Begins a fresh report for a new visit to card.apple.com ([where] = "on screen" / "in background"). */
    /** Each visit starts a new section; the report keeps the last few hundred lines across visits. */
    fun startReport(where: String) {
        val head = "── ${java.time.LocalDateTime.now().withNano(0)} · app ${dev.cardwallet.applecard.BuildConfig.VERSION_NAME} · $where"
        _report.value = (_report.value + "" + head).takeLast(300).dropWhile { it.isEmpty() }
        runCatching { reportFile.writeText(_report.value.joinToString("\n")) }
    }
    fun addReport(line: String) {
        _report.value = (_report.value + "${java.time.LocalTime.now().withNano(0)} $line").takeLast(300)
        runCatching { reportFile.writeText(_report.value.joinToString("\n")) }
    }

    /**
     * card.apple.com keeps its sign-in in the page's sessionStorage, which disappears when the app
     * closes. Saving it lets the next visit pick the same session back up while Apple still honours it.
     */
    var webSessionId: String?
        get() = runCatching { sessionFile.readText().trim().ifEmpty { null } }.getOrNull()
        set(v) { runCatching { if (v == null) sessionFile.delete() else sessionFile.writeText(v) } }

    private val _data = MutableStateFlow(CardData())
    val data: StateFlow<CardData> = _data.asStateFlow()

    private val _captures = MutableStateFlow<List<Capture>>(emptyList())
    val captures: StateFlow<List<Capture>> = _captures.asStateFlow()

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    data class Settings(val creditLimitOverride: Double? = null, val biometricLock: Boolean = false, val showLogos: Boolean = true)

    suspend fun load() = withContext(Dispatchers.IO) {
        _report.value = runCatching { reportFile.readLines() }.getOrDefault(emptyList())
        _settings.value = runCatching {
            val o = JSONObject(settingsFile.readText())
            Settings(if (o.has("cl")) o.getDouble("cl") else null, o.optBoolean("bio"), o.optBoolean("logos", true))
        }.getOrDefault(Settings())
        // Data saved by older versions (schema < 2) came from a guessing parser and may be wrong: drop it.
        _data.value = runCatching {
            val o = JSONObject(file.readText())
            if (o.optInt("schema", 1) < CardData.SCHEMA) { file.delete(); null } else CardData.fromJson(o)
        }.getOrNull() ?: CardData()
    }

    private suspend fun save(d: CardData) = withContext(Dispatchers.IO) {
        _data.value = d
        if (d.source == DataSource.NONE) file.delete() else {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(d.toJson().toString())
            tmp.renameTo(file)
        }
    }

    suspend fun updateSettings(s: Settings) = withContext(Dispatchers.IO) {
        _settings.value = s
        settingsFile.writeText(JSONObject().apply { s.creditLimitOverride?.let { put("cl", it) }; put("bio", s.biometricLock); put("logos", s.showLogos) }.toString())
    }

    /**
     * Import an Apple Card "Export Transactions" CSV. Returns the number of transactions read.
     * [fullHistory] = the app's own sync exported every year, so it replaces all transactions.
     * Otherwise (a file you picked) it replaces only the days the file covers.
     */
    suspend fun importCsv(text: String, fullHistory: Boolean = false): Int {
        val parsed = withContext(Dispatchers.Default) { CsvImporter.parse(text) }
        writeLock.lock()
        try { return importParsed(parsed, fullHistory) } finally { writeLock.unlock() }
    }

    private suspend fun importParsed(parsed: List<Transaction>, fullHistory: Boolean): Int {
        val cur = _data.value
        val base = if (cur.source == DataSource.NONE) CardData(source = DataSource.CSV) else cur
        val merged = if (fullHistory || parsed.isEmpty()) parsed else {
            val from = parsed.minOf { it.date }
            val to = parsed.maxOf { it.date }
            base.transactions.filter { it.date.isBefore(from) || it.date.isAfter(to) } + parsed
        }
        save(base.copy(
            source = if (base.source == DataSource.LIVE) DataSource.LIVE else DataSource.CSV,
            transactions = merged.sortedByDescending { it.epochMillis },
            lastSyncEpoch = System.currentTimeMillis(),
        ))
        return parsed.size
    }

    /** Called by the sign-in WebView for every JSON response from Apple's servicing API. */
    suspend fun ingestLive(url: String, body: String) {
        val result = withContext(Dispatchers.Default) { runCatching { LiveExtractor.extract(url, body) }.getOrNull() }
        _captures.value = (listOf(Capture(System.currentTimeMillis(), url, body.take(200_000), result != null)) + _captures.value).take(60)
        result ?: return
        writeLock.lock()
        try { applyLive(result) } finally { writeLock.unlock() }
    }

    private suspend fun applyLive(result: LiveExtractor.Result) {
        val cur = _data.value
        val base = if (cur.source == DataSource.NONE) CardData(source = DataSource.LIVE) else cur
        val statements = (base.statements.associateBy { it.year * 100 + it.month } +
            result.statements.associateBy { it.year * 100 + it.month }).values.sortedBy { it.year * 100 + it.month }
        val touchesSavings = result.savingsBalance != null || result.savingsApy != null || result.savingsInterestYtd != null ||
            result.savingsTx.isNotEmpty() || result.savingsHistory.isNotEmpty()
        val savings = if (touchesSavings) {
            val old = base.savings
            val bal = result.savingsBalance ?: old?.balance ?: 0.0
            val day = 86_400_000L
            val points = (old?.history.orEmpty() + result.savingsHistory +
                (if (result.savingsBalance != null) listOf(System.currentTimeMillis() to bal) else emptyList()))
                .associateBy { it.first / day }.values.sortedBy { it.first }
            Savings(
                balance = bal,
                apy = result.savingsApy ?: old?.apy,
                interestYtd = result.savingsInterestYtd ?: old?.interestYtd,
                interestTotal = result.savingsInterestTotal ?: old?.interestTotal,
                history = points.takeLast(400),
                transactions = (result.savingsTx + old?.transactions.orEmpty()).distinctBy { "${it.epochMillis}-${it.amount}-${it.title}" }
                    .sortedByDescending { it.epochMillis },
            )
        } else base.savings
        save(base.copy(
            source = DataSource.LIVE,
            summary = base.summary.merge(result.summary),
            installments = result.installments ?: base.installments,
            bankAccounts = result.bankAccounts ?: base.bankAccounts,
            scheduledPayments = result.scheduledPayments ?: base.scheduledPayments,
            statements = statements,
            savings = savings,
            lastSyncEpoch = System.currentTimeMillis(),
        ))
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        file.delete()
        reportFile.delete(); _report.value = emptyList()
        webSessionId = null
        savedCard.clear()
        _captures.value = emptyList()
        _data.value = CardData()
    }

    fun capturesAsJson(): String = JSONArray().apply {
        _captures.value.forEach { put(JSONObject().put("t", it.epochMillis).put("url", it.url).put("body", it.body)) }
    }.toString(2)
}
