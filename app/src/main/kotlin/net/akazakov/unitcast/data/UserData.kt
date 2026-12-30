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
data class HistoryEntry(val text: String, val answer: String, val picks: List<PickedReading> = emptyList())

/** What the app remembers about the user, on the disk of the device. Writes outlive the screen. */
class UserData(private val store: DataStore<Preferences>, private val scope: CoroutineScope) {
    /** Latest first. */
    val history: StateFlow<List<HistoryEntry>> =
        store.data.map { readHistory(it[HISTORY]) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Keys of the units that the user copies often, most copied first. */
    val favourites: StateFlow<List<String>> =
        store.data.map { favouritesOf(readCounts(it[UNITS])) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun remember(entry: HistoryEntry) = change { data ->
        val older = readHistory(data[HISTORY]).filterNot { it.text == entry.text && it.picks == entry.picks }
        data[HISTORY] = (listOf(entry) + older).take(HISTORY_SIZE).joinToString("\n") { it.line() }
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

private fun HistoryEntry.line(): String =
    (listOf(text, answer).map { it.replace(Regex("[\t\n]"), " ") } + picks.map { it.encoded() }).joinToString("\t")

private fun readHistory(stored: String?): List<HistoryEntry> = stored.orEmpty().lines().mapNotNull { line ->
    val parts = line.split('\t')
    if (parts.size < 2) null else HistoryEntry(parts[0], parts[1], parts.drop(2).mapNotNull(PickedReading::decoded))
}

/** Counts by unit, the latest pick first. */
private fun readCounts(stored: String?): Map<String, Int> = stored.orEmpty().lines().mapNotNull { line ->
    line.substringBefore('\t').toIntOrNull()?.let { line.substringAfter('\t') to it }
}.toMap()

private fun favouritesOf(counts: Map<String, Int>): List<String> =
    counts.entries.filter { it.value >= PICKS_OF_FAVOURITE }.sortedByDescending { it.value }.map { it.key }
