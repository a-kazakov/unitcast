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
 * of its units. The query lasts until the user starts the next one, also in another process.
 */
internal class CurrentQuery(private val userData: UserData, private val saved: SavedStateHandle) {
    /** The version of the query that is in the history now. */
    private var recorded: HistoryEntry?
        get() = saved.get<String>(RECORDED)?.let(HistoryEntry::decoded)
        set(value) {
            saved[RECORDED] = value?.encoded()
        }

    /** Puts [entry], a query with these [units], into the history instead of the earlier version. */
    fun record(entry: HistoryEntry, units: List<String>) {
        saved[WRITTEN] = units.toTypedArray()
        val known = recorded
        // The answer to the same query may change with the time. That does not bring an entry back that was cleared.
        val isCleared = known != null && known.hasSameQueryAs(entry) && known !in userData.history.value
        if (entry != known && !isCleared) {
            userData.remember(entry, replaced = known)
            recorded = entry
        }
    }

    /** The user has copied an answer in these [units]. */
    fun copy(units: List<String>) {
        saved[COPIED] = (units(COPIED) + units).toTypedArray()
    }

    /** Counts the units of the query as it is now. If it changes after that, the new ones replace them. */
    fun finish() {
        val units = units(WRITTEN) + units(COPIED)
        val counted = units(COUNTED)
        if (units != counted) userData.count(added = units - counted, removed = counted - units)
        saved[COUNTED] = units.toTypedArray()
    }

    fun startNext() {
        finish()
        recorded = null
        listOf(WRITTEN, COPIED, COUNTED).forEach { saved.remove<Array<String>>(it) }
    }

    /** If the history was cleared, the query may enter it again. */
    fun recordAgain() {
        if (recorded !in userData.history.value) recorded = null
    }

    private fun units(key: String): Set<String> = saved.get<Array<String>>(key).orEmpty().toSet()
}
