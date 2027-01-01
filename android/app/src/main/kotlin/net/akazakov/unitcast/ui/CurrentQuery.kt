package net.akazakov.unitcast.ui

import androidx.lifecycle.SavedStateHandle
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.data.UserData

private const val RECORDED = "recorded"
private const val WRITTEN = "written"
private const val COPIED = "copied"
private const val COUNTED = "counted"

/**
 * What a query leaves in [userData], however often the user changes it: one entry in the history, and one use of each
 * of its units and its languages. The query lasts until the user starts the next one, even in another process.
 */
internal class CurrentQuery(private val userData: UserData, private val saved: SavedStateHandle) {
    private val units = Uses(saved, "", userData::count)
    private val languages = Uses(saved, "languages_", userData::countLanguages)

    /** The version of the query that is in the history now. */
    private var recorded: HistoryEntry?
        get() = saved.get<String>(RECORDED)?.let { userData.usage.read(it).firstOrNull() }
        set(value) {
            saved[RECORDED] = value?.let { userData.usage.restore("", listOf(it)) }
        }

    /** Puts [entry], a query with these [units] and [languages], into the history instead of the earlier version. */
    fun record(entry: HistoryEntry, units: Collection<String>, languages: Collection<String>) {
        this.units.write(units)
        this.languages.write(languages)
        val known = recorded
        // The answer to the same query may change with the time. That does not bring back an entry that was cleared.
        val isCleared = known != null && userData.usage.same(known, entry) && known !in userData.history.value
        if (entry != known && !isCleared) {
            userData.remember(entry, replaced = known)
            recorded = entry
        }
    }

    /** The user has copied an answer in these [units]. */
    fun copy(units: List<String>) = this.units.copy(units)

    /** Counts what the query uses now. If it changes after that, the new uses replace these. */
    fun finish() {
        units.finish()
        languages.finish()
    }

    fun startNext() {
        finish()
        recorded = null
        units.forget()
        languages.forget()
    }

    /** If the history was cleared, the query may enter it again. */
    fun recordAgain() {
        if (recorded !in userData.history.value) recorded = null
    }
}

/** What a query uses of one kind. The [count] gets what it added and what it does not use any more. */
private class Uses(
    private val saved: SavedStateHandle,
    private val prefix: String,
    private val count: (added: Set<String>, removed: Set<String>) -> Unit,
) {
    fun write(used: Collection<String>) = put(WRITTEN, used)

    fun copy(used: Collection<String>) = put(COPIED, all(COPIED) + used)

    fun finish() {
        val used = all(WRITTEN) + all(COPIED)
        val counted = all(COUNTED)
        if (used != counted) count(used - counted, counted - used)
        put(COUNTED, used)
    }

    fun forget() = listOf(WRITTEN, COPIED, COUNTED).forEach { saved.remove<Array<String>>(prefix + it) }

    private fun put(key: String, used: Collection<String>) {
        saved[prefix + key] = used.toTypedArray()
    }

    private fun all(key: String): Set<String> = saved.get<Array<String>>(prefix + key).orEmpty().toSet()
}
