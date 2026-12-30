package net.akazakov.unitcast.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.akazakov.unitcast.calculation.PickedReading
import java.time.Clock

private const val HISTORY_SIZE = 100

/** A query that had an answer. */
data class HistoryEntry(val text: String, val answer: String, val picks: List<PickedReading> = emptyList()) {
    /** One line. */
    fun encoded(): String =
        (listOf(text, answer).map { it.replace(Regex("[\t\n]"), " ") } + picks.map { it.encoded() }).joinToString("\t")

    /** Whether both ask the same thing. The answer may have changed since. */
    fun hasSameQueryAs(other: HistoryEntry): Boolean = text == other.text && readings() == other.readings()

    private fun readings() = picks.map { it.copy(isDefault = false) }.toSet()

    companion object {
        fun decoded(line: String): HistoryEntry? {
            val parts = line.split('\t')
            if (parts.size < 2) return null
            return HistoryEntry(parts[0], parts[1], parts.drop(2).mapNotNull(PickedReading::decoded))
        }
    }
}

/** What the app remembers about the user, on the disk of the device. Writes outlive the screen. */
class UserData(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Latest first. */
    val history: StateFlow<List<HistoryEntry>> =
        store.data.map { readHistory(it[HISTORY]) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * Keys of the units that the user has recently used, the most frequent first. The first list waits for the disk.
     */
    val favourites: Flow<List<String>> =
        store.data.map { UnitScores.decoded(it[UNITS]).ranked() }.distinctUntilChanged()
            .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /** Puts [entry] on top. It takes the place of an earlier one with the same query, and of [replaced]. */
    fun remember(entry: HistoryEntry, replaced: HistoryEntry? = null) = change { data ->
        val older = readHistory(data[HISTORY]).filterNot { old ->
            old.hasSameQueryAs(entry) || (replaced != null && old.hasSameQueryAs(replaced))
        }
        data[HISTORY] = (listOf(entry) + older).take(HISTORY_SIZE).joinToString("\n") { it.encoded() }
    }

    fun clearHistory() = change { it.remove(HISTORY) }

    /** Counts one use of each unit of [added], and takes back one of each unit of [removed]. */
    fun count(added: Set<String>, removed: Set<String> = emptySet()) = change { data ->
        data[UNITS] = UnitScores.decoded(data[UNITS]).after(added, removed, clock.instant()).encoded()
    }

    private fun change(edit: (MutablePreferences) -> Unit) {
        scope.launch { store.edit(edit) }
    }

    private companion object {
        val HISTORY = stringPreferencesKey("history")
        val UNITS = stringPreferencesKey("units")
    }
}

private fun readHistory(stored: String?): List<HistoryEntry> =
    stored.orEmpty().lines().mapNotNull(HistoryEntry::decoded)
