package net.akazakov.unitcast.data

import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.keptAfterEdit
import java.time.Duration
import java.time.Instant
import kotlin.math.pow

/** After this time, a use of a unit is worth half as much, so the units of a new country take over within days. */
private val HALF_LIFE = Duration.ofDays(7)

internal const val HISTORY_SIZE = 1_000

private const val MOST_KEPT = 50

/** How often the user has lately used each unit or language. Every use adds 1 to its score, and all scores fade. */
internal class Scores private constructor(private val uses: Map<String, Use>) {
    /** The [score] of a unit at the time of its [last] use. */
    private class Use(val score: Double, val last: Instant) {
        fun scoreAt(now: Instant): Double {
            // The clock of the device may have been set back.
            val age = maxOf(Duration.ZERO, Duration.between(last, now))
            return score * 0.5.pow(age.toMillis().toDouble() / HALF_LIFE.toMillis())
        }
    }

    /** The score of each unit at the moment [now], the highest first. */
    fun ranked(now: Instant): Map<String, Double> =
        uses.mapValues { it.value.scoreAt(now) }.toList().sortedByDescending { it.second }.toMap()

    /** After a use of each unit of [added] at the moment [now], and without an earlier use of those of [removed]. */
    fun after(added: Set<String>, removed: Set<String>, now: Instant): Scores {
        fun scoreOf(unit: String) = uses[unit]?.scoreAt(now) ?: 0.0
        val changed = added.associateWith { scoreOf(it) + 1 } + removed.associateWith { scoreOf(it) - 1 }
        val all = uses + changed.mapValues { (_, score) -> Use(score, now) }
        val kept = all.entries.filter { it.value.score > 0 }.sortedByDescending { it.value.scoreAt(now) }
        return Scores(kept.take(MOST_KEPT).associate { it.toPair() })
    }

    fun encoded(): String =
        uses.entries.joinToString("\n") { (unit, use) -> "${use.score}\t${use.last.toEpochMilli()}\t$unit" }

    companion object {
        /** Lines that it cannot read, such as those of the versions before 0.1.3, are dropped. */
        fun decoded(text: String?): Scores = Scores(
            text.orEmpty().lines().map { it.split('\t') }.mapNotNull { parts ->
                val score = parts[0].toDoubleOrNull()
                val last = parts.getOrNull(1)?.toLongOrNull()
                if (score == null || last == null || parts.size < 3) {
                    null
                } else {
                    parts[2] to Use(score, Instant.ofEpochMilli(last))
                }
            }.toMap(),
        )
    }
}

/** A local stand-in for use by DataStore and screen tests, including edits and clock changes. */
internal object FakeUsage : StoredUsage {
    override fun read(stored: String) = stored.lines().mapNotNull {
        val fields = it.split('\t')
        if (fields.size < 2) return@mapNotNull null
        HistoryEntry(fields[0], fields[1], fields.drop(2).mapNotNull(PickedReading::decoded))
    }

    override fun same(left: HistoryEntry, right: HistoryEntry) =
        left.text == right.text && left.picks.map { it.copy(isDefault = false) }.toSet() ==
            right.picks.map { it.copy(isDefault = false) }.toSet()

    override fun remember(stored: String, entry: HistoryEntry, replaced: HistoryEntry?): String {
        val rest = read(stored).filterNot { same(it, entry) || (replaced != null && same(it, replaced)) }
        return restore("", listOf(entry) + rest)
    }

    override fun restore(stored: String, entries: List<HistoryEntry>) =
        (read(stored) + entries).take(HISTORY_SIZE).joinToString("\n") {
            (listOf(it.text, it.answer) + it.picks.map(PickedReading::encoded)).joinToString("\t")
        }

    override fun move(picks: List<PickedReading>, before: String, after: String) = picks.keptAfterEdit(before, after)

    override fun ranked(stored: String, now: Instant) = Scores.decoded(stored).ranked(now)

    override fun update(stored: String, added: Set<String>, removed: Set<String>, now: Instant) =
        Scores.decoded(stored).after(added, removed, now).encoded()
}
