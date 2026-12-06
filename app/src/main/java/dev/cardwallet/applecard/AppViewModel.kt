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
    data object Rewards : Screen
    data object CardInfo : Screen
    /** Signed-in browser session on card.apple.com. */
    data class Web(val path: String = "", val title: String = "Apple Card", val hint: String? = null) : Screen {
        /** Sign-in/sync visits return to the app by themselves once the sync finishes; task pages (pay, autopay…) stay open. */
        val autoClose: Boolean get() = hint == null
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)
    val loaded = mutableStateOf(false)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val toast = mutableStateOf<String?>(null)

    init {
        viewModelScope.launch { repo.load(); loaded.value = true }
    }

    val current: Screen get() = stack.last()

    fun go(s: Screen) { stack.add(s) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun say(msg: String) { toast.value = msg }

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
