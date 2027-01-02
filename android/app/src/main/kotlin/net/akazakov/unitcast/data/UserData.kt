package net.akazakov.unitcast.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
import java.time.temporal.ChronoUnit

/** A query that had an answer. */
data class HistoryEntry(val text: String, val answer: String, val picks: List<PickedReading> = emptyList())

/** What the app remembers about the user, on the disk of the device. Writes outlive the screen. */
class UserData(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    internal val usage: StoredUsage,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Latest first. */
    val history: StateFlow<List<HistoryEntry>> =
        store.data.map { it[HISTORY] }.distinctUntilChanged().map { usage.read(it.orEmpty()) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * The scores of the units that the user has recently used, the highest first. The first map waits for the disk.
     * Every
     * collector gets the scores of the hour when it starts, because they fade even without a new use. They stay the
     * same for an hour, so what depends on them can be kept.
     */
    val favourites: Flow<Map<String, Double>> = scoresIn(UNITS)

    /** The same for the languages in which the user has recently written. */
    val languageScores: Flow<Map<String, Double>> = scoresIn(LANGUAGE_SCORES)

    /** The languages of the queries, or `null` before the first launch. The first value waits for the disk. */
    val languages: Flow<List<String>?> =
        store.data.map { it[LANGUAGES]?.lines() }.distinctUntilChanged()
            .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /** Whether the on-device model may interpret a query. It may, until the user switches it off. */
    val usesModel: Flow<Boolean> = store.data.map { it[USES_MODEL] ?: true }.distinctUntilChanged()

    fun useModel(isOn: Boolean) = change { it[USES_MODEL] = isOn }

    /** Puts [entry] on top. It takes the place of an earlier one with the same query, and of [replaced]. */
    fun remember(entry: HistoryEntry, replaced: HistoryEntry? = null) = change { data ->
        data[HISTORY] = usage.remember(data[HISTORY].orEmpty(), entry, replaced)
    }

    fun clearHistory() = change { it.remove(HISTORY) }

    /** Puts the [cleared] entries back, below those that are newer. */
    fun restoreHistory(cleared: List<HistoryEntry>) = change { data ->
        data[HISTORY] = usage.restore(data[HISTORY].orEmpty(), cleared)
    }

    /** Counts one use of each unit of [added], and takes back one of each unit of [removed]. */
    fun count(added: Set<String>, removed: Set<String> = emptySet()) = count(UNITS, added, removed)

    /** The same for languages. */
    fun countLanguages(added: Set<String>, removed: Set<String> = emptySet()) = count(LANGUAGE_SCORES, added, removed)

    fun chooseLanguages(languages: List<String>) = change { it[LANGUAGES] = languages.joinToString("\n") }

    /** Stores the [first] list, unless there is one. */
    fun setUpLanguages(first: () -> List<String>) = change {
        if (LANGUAGES !in it) it[LANGUAGES] = first().joinToString("\n")
    }

    private fun scoresIn(list: Preferences.Key<String>): Flow<Map<String, Double>> =
        store.data.map { it[list] }.distinctUntilChanged()
            .shareIn(scope, SharingStarted.Eagerly, replay = 1)
            .map { usage.ranked(it.orEmpty(), clock.instant().truncatedTo(ChronoUnit.HOURS)) }

    private fun count(list: Preferences.Key<String>, added: Set<String>, removed: Set<String>) = change { data ->
        data[list] = usage.update(data[list].orEmpty(), added, removed, clock.instant())
    }

    private fun change(edit: (MutablePreferences) -> Unit) {
        scope.launch { store.edit(edit) }
    }

    private companion object {
        val HISTORY = stringPreferencesKey("history")
        val UNITS = stringPreferencesKey("units")
        val LANGUAGES = stringPreferencesKey("languages")
        val USES_MODEL = booleanPreferencesKey("uses_model")
        val LANGUAGE_SCORES = stringPreferencesKey("language_scores")
    }
}
