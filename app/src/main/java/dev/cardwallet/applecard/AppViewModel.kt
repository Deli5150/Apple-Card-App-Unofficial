package dev.cardwallet.applecard

import android.app.Application
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cardwallet.applecard.data.Period
import dev.cardwallet.applecard.data.Repository
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Pay : Screen
    data class Activity(val period: Period = Period.YEAR) : Screen
    data object Balance : Screen
    data object Savings : Screen
    /** month == null → whole year. */
    data class TxList(val year: Int, val month: Int? = null) : Screen
    data class TxDetail(val id: String) : Screen
    data class Statement(val year: Int, val month: Int) : Screen
    data class Group(val title: String, val byCategory: Boolean, val key: String, val period: Period, val back: Int) : Screen
    data object Search : Screen
    data object Account : Screen
    data object Inspector : Screen
    data object Recurring : Screen
    data object Installments : Screen
    data class Installment(val id: String) : Screen
    data object Rewards : Screen
    data object CardInfo : Screen
    /** Pay [amount] inside the app (card.apple.com runs out of sight). */
    data class Payment(val amount: Double) : Screen
    /** Signed-in browser session on card.apple.com. */
    data class Web(
        val path: String = "",
        val title: String = "Apple Card",
        val hint: String? = null,
        /** Fill this amount into card.apple.com's payment form and open Apple's confirmation screen. */
        val payAmount: Double? = null,
    ) : Screen {
        /** Sign-in/sync visits return to the app by themselves once the sync finishes; task pages (pay, autopay…) stay open. */
        val autoClose: Boolean get() = hint == null
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)
    val loaded = mutableStateOf(false)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val toast = mutableStateOf<String?>(null)

    /** A hidden card.apple.com session is refreshing data right now. */
    val backgroundSyncing = mutableStateOf(false)
    /** Apple ended the saved session; the home screen asks you to sign in again. */
    val needsSignIn = mutableStateOf(false)

    init {
        viewModelScope.launch {
            repo.load(); loaded.value = true
            maybeBackgroundSync()
        }
    }

    /** Refresh quietly when the app opens, if you've signed in before and the data is over 10 minutes old. */
    fun maybeBackgroundSync(force: Boolean = false) {
        val d = repo.data.value
        if (d.source != dev.cardwallet.applecard.data.DataSource.LIVE || backgroundSyncing.value) return
        val age = System.currentTimeMillis() - (d.lastSyncEpoch ?: 0)
        if (force || age > 10 * 60_000) backgroundSyncing.value = true
    }

    fun endBackgroundSync(needsSignIn: Boolean) {
        if (!backgroundSyncing.value) return
        backgroundSyncing.value = false
        if (needsSignIn) this.needsSignIn.value = true
    }

    fun markSynced() { needsSignIn.value = false }

    val current: Screen get() = stack.last()

    fun go(s: Screen) { stack.add(s) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun say(msg: String) { toast.value = msg }

    /** From the app's own sync: report the outcome in the sync report instead of a toast. */
    fun importSyncedCsv(text: String, complete: Boolean) = viewModelScope.launch {
        runCatching { repo.importCsv(text, fullHistory = complete) }
            .onSuccess { repo.addReport("✓ Read $it transactions from the export" + if (!complete) " (partial; older entries kept)" else "") }
            .onFailure { repo.addReport("✗ Couldn't read the export: ${it.message}") }
    }

    fun importCsv(text: String, fullHistory: Boolean = false) = viewModelScope.launch {
        runCatching { repo.importCsv(text, fullHistory) }
            .onSuccess { say("Imported $it transactions") }
            .onFailure { say(it.message ?: "Couldn't read that file") }
    }

    fun ingest(url: String, body: String) = viewModelScope.launch { repo.ingestLive(url, body) }

    /** Leave the card.apple.com screen once its sync is done (only if it's still the screen on top). */
    fun finishWebSession() = viewModelScope.launch {
        kotlinx.coroutines.delay(600) // let the last messages land
        if (current is Screen.Web) back()
    }

    fun updateSettings(s: Repository.Settings) = viewModelScope.launch { repo.updateSettings(s) }
    fun clearAll() = viewModelScope.launch { repo.clearAll(); say("Data removed from this device") }
}
