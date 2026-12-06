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
    private val file = File(context.filesDir, "card_data.json")
    private val settingsFile = File(context.filesDir, "settings.json")

    private val _data = MutableStateFlow(CardData())
    val data: StateFlow<CardData> = _data.asStateFlow()

    private val _captures = MutableStateFlow<List<Capture>>(emptyList())
    val captures: StateFlow<List<Capture>> = _captures.asStateFlow()

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    data class Settings(val creditLimitOverride: Double? = null, val biometricLock: Boolean = false)

    suspend fun load() = withContext(Dispatchers.IO) {
        _settings.value = runCatching {
            val o = JSONObject(settingsFile.readText())
            Settings(if (o.has("cl")) o.getDouble("cl") else null, o.optBoolean("bio"))
        }.getOrDefault(Settings())
        _data.value = runCatching { CardData.fromJson(JSONObject(file.readText())) }.getOrNull() ?: DemoData.generate()
    }

    private suspend fun save(d: CardData) = withContext(Dispatchers.IO) {
        _data.value = d
        if (d.source == DataSource.DEMO) file.delete() else {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(d.toJson().toString())
            tmp.renameTo(file)
        }
    }

    suspend fun updateSettings(s: Settings) = withContext(Dispatchers.IO) {
        _settings.value = s
        settingsFile.writeText(JSONObject().apply { s.creditLimitOverride?.let { put("cl", it) }; put("bio", s.biometricLock) }.toString())
    }

    /** Import an Apple Card "Export Transactions" CSV. Returns the number of transactions read. */
    suspend fun importCsv(text: String): Int {
        val parsed = withContext(Dispatchers.Default) { CsvImporter.parse(text) }
        val cur = _data.value
        val base = if (cur.source == DataSource.DEMO) CardData(source = DataSource.CSV) else cur
        val keep = base.transactions.filter { it.source == "live" }
        val merged = dedupe(keep + parsed)
        save(base.copy(
            source = if (base.source == DataSource.LIVE) DataSource.LIVE else DataSource.CSV,
            transactions = merged,
            lastSyncEpoch = System.currentTimeMillis(),
        ))
        return parsed.size
    }

    /** Called by the sign-in WebView for every JSON response from Apple's servicing API. */
    suspend fun ingestLive(url: String, body: String) {
        val result = withContext(Dispatchers.Default) { runCatching { LiveExtractor.extract(url, body) }.getOrNull() }
        _captures.value = (listOf(Capture(System.currentTimeMillis(), url, body.take(200_000), result != null)) + _captures.value).take(60)
        result ?: return
        val cur = _data.value
        val base = if (cur.source == DataSource.DEMO) CardData(source = DataSource.LIVE) else cur
        val statements = (base.statements.associateBy { it.year * 100 + it.month } +
            result.statements.associateBy { it.year * 100 + it.month }).values.sortedBy { it.year * 100 + it.month }
        val savings = if (result.savingsBalance != null || result.savingsTx.isNotEmpty() || result.savingsApy != null) {
            val old = base.savings
            val bal = result.savingsBalance ?: old?.balance ?: 0.0
            val hist = (old?.history.orEmpty() + (System.currentTimeMillis() to bal)).takeLast(400)
            Savings(
                balance = bal,
                apy = result.savingsApy ?: old?.apy,
                history = hist,
                transactions = (result.savingsTx + old?.transactions.orEmpty()).distinctBy { "${it.epochMillis}-${it.amount}-${it.title}" }
                    .sortedByDescending { it.epochMillis },
            )
        } else base.savings
        save(base.copy(
            source = DataSource.LIVE,
            summary = base.summary.merge(result.summary),
            transactions = dedupe(result.transactions + base.transactions),
            statements = statements,
            savings = savings,
            lastSyncEpoch = System.currentTimeMillis(),
        ))
    }

    /** Prefer live records over CSV ones describing the same purchase. Pending entries get replaced. */
    private fun dedupe(list: List<Transaction>): List<Transaction> {
        val byId = LinkedHashMap<String, Transaction>()
        list.forEach { byId.putIfAbsent(it.id, it) }
        val seen = HashSet<String>()
        return byId.values
            .sortedWith(compareBy<Transaction> { if (it.source == "live") 0 else 1 }.thenBy { if (it.pending) 1 else 0 })
            .filter { t -> seen.add("${t.date}|${"%.2f".format(t.amount)}|${t.merchant.lowercase().take(6)}") }
            .sortedByDescending { it.epochMillis }
    }

    suspend fun resetToDemo() = save(DemoData.generate())

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        file.delete()
        _captures.value = emptyList()
        _data.value = DemoData.generate()
    }

    fun capturesAsJson(): String = JSONArray().apply {
        _captures.value.forEach { put(JSONObject().put("t", it.epochMillis).put("url", it.url).put("body", it.body)) }
    }.toString(2)
}
