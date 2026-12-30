package net.akazakov.unitcast.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.akazakov.unitcast.calculation.PickedReading

private const val HISTORY_SIZE = 100
private const val UNITS_KEPT = 50

/** A unit moves up after the user has copied an answer in it this many times. */
private const val PICKS_OF_FAVOURITE = 2

/** A query that had an answer. */
data class HistoryEntry(val text: String, val answer: String, val picks: List<PickedReading> = emptyList()) {
    /** One line. */
    fun encoded(): String =
        (listOf(text, answer).map { it.replace(Regex("[\t\n]"), " ") } + picks.map { it.encoded() }).joinToString("\t")

    /** Whether both ask the same thing. The answer may have changed since. */
    fun hasSameQueryAs(other: HistoryEntry): Boolean = text == other.text && picks == other.picks

    companion object {
        fun decoded(line: String): HistoryEntry? {
            val parts = line.split('\t')
            if (parts.size < 2) return null
            return HistoryEntry(parts[0], parts[1], parts.drop(2).mapNotNull(PickedReading::decoded))
        }
    }
}

/** What the app remembers about the user, on the disk of the device. Writes outlive the screen. */
class UserData(private val store: DataStore<Preferences>, private val scope: CoroutineScope) {
    /** Latest first. */
    val history: StateFlow<List<HistoryEntry>> =
        store.data.map { readHistory(it[HISTORY]) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Keys of the units that the user copies often, most copied first. */
    val favourites: StateFlow<List<String>> =
        store.data.map { favouritesOf(readCounts(it[UNITS])) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Puts [entry] on top. It takes the place of an earlier one with the same query, and of [replaced]. */
    fun remember(entry: HistoryEntry, replaced: HistoryEntry? = null) = change { data ->
        val older = readHistory(data[HISTORY]).filterNot { old ->
            old.hasSameQueryAs(entry) || (replaced != null && old.hasSameQueryAs(replaced))
        }
        data[HISTORY] = (listOf(entry) + older).take(HISTORY_SIZE).joinToString("\n") { it.encoded() }
    }

    fun clearHistory() = change { it.remove(HISTORY) }

    fun countPick(unit: String) = change { data ->
        val counts = readCounts(data[UNITS])
        val changed = listOf(unit to (counts[unit] ?: 0) + 1) + (counts - unit).toList()
        data[UNITS] = changed.take(UNITS_KEPT).joinToString("\n") { (key, count) -> "$count\t$key" }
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

/** Counts by unit, the latest pick first. */
private fun readCounts(stored: String?): Map<String, Int> = stored.orEmpty().lines().mapNotNull { line ->
    line.substringBefore('\t').toIntOrNull()?.let { line.substringAfter('\t') to it }
}.toMap()

private fun favouritesOf(counts: Map<String, Int>): List<String> =
    counts.entries.filter { it.value >= PICKS_OF_FAVOURITE }.sortedByDescending { it.value }.map { it.key }
