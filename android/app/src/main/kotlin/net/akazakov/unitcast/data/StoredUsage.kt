package net.akazakov.unitcast.data

import net.akazakov.unitcast.bindings.SavedEntry
import net.akazakov.unitcast.bindings.movedPicks
import net.akazakov.unitcast.bindings.rankedScores
import net.akazakov.unitcast.bindings.readHistory
import net.akazakov.unitcast.bindings.restoreHistory
import net.akazakov.unitcast.bindings.sameQuery
import net.akazakov.unitcast.bindings.updateScores
import net.akazakov.unitcast.calculation.PickedReading
import java.time.Instant

/** Storage passes the current rows on every edit, including concurrent copies and undo. */
interface StoredUsage {
    fun read(stored: String): List<HistoryEntry>

    fun remember(stored: String, entry: HistoryEntry, replaced: HistoryEntry?): String

    fun restore(stored: String, entries: List<HistoryEntry>): String

    fun same(left: HistoryEntry, right: HistoryEntry): Boolean

    fun move(picks: List<PickedReading>, before: String, after: String): List<PickedReading>

    fun ranked(stored: String, now: Instant): Map<String, Double>

    fun update(stored: String, added: Set<String>, removed: Set<String>, now: Instant): String
}

internal object CoreUsage : StoredUsage {
    private fun HistoryEntry.saved() = SavedEntry(text, answer, picks.map(PickedReading::encoded))

    override fun read(stored: String) = readHistory(stored).map {
        HistoryEntry(it.text, it.answer, it.picks.mapNotNull(PickedReading::decoded))
    }

    override fun remember(stored: String, entry: HistoryEntry, replaced: HistoryEntry?) =
        net.akazakov.unitcast.bindings.remember(stored, entry.saved(), replaced?.saved())

    override fun restore(stored: String, entries: List<HistoryEntry>) =
        restoreHistory(stored, entries.map { it.saved() })

    override fun same(left: HistoryEntry, right: HistoryEntry) = sameQuery(left.saved(), right.saved())

    override fun move(picks: List<PickedReading>, before: String, after: String): List<PickedReading> {
        if (picks.isEmpty()) return emptyList()
        return movedPicks(picks.map(PickedReading::encoded), before, after).mapNotNull(PickedReading::decoded)
    }

    override fun ranked(stored: String, now: Instant): Map<String, Double> =
        rankedScores(stored, now.toEpochMilli()).associate { it.key to it.score }

    override fun update(stored: String, added: Set<String>, removed: Set<String>, now: Instant) =
        updateScores(stored, added.toList(), removed.toList(), now.toEpochMilli())
}
