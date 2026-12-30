package net.akazakov.unitcast.data

import java.time.Duration
import java.time.Instant
import kotlin.math.pow

/** After this time, a use of a unit is worth half as much, so the units of a new country take over within days. */
private val HALF_LIFE = Duration.ofDays(7)

private const val UNITS_KEPT = 50

/** How often the user has lately used each unit. Every use adds 1 to the score of a unit, and all scores fade. */
internal class UnitScores private constructor(private val uses: Map<String, Use>) {
    /** The [score] of a unit at the time of its [last] use. */
    private class Use(val score: Double, val last: Instant) {
        fun scoreAt(now: Instant): Double {
            // The clock of the device may have been set back.
            val age = maxOf(Duration.ZERO, Duration.between(last, now))
            return score * 0.5.pow(age.toMillis().toDouble() / HALF_LIFE.toMillis())
        }
    }

    /**
     * The score of each unit at the time of the last use of any, the highest first. All scores fade alike, so their
     * proportions are the same at any time.
     */
    fun ranked(): Map<String, Double> {
        val now = uses.values.maxOfOrNull { it.last } ?: return emptyMap()
        return uses.mapValues { it.value.scoreAt(now) }.toList().sortedByDescending { it.second }.toMap()
    }

    /** After a use of each unit of [added] at the moment [now], and without an earlier use of those of [removed]. */
    fun after(added: Set<String>, removed: Set<String>, now: Instant): UnitScores {
        fun scoreOf(unit: String) = uses[unit]?.scoreAt(now) ?: 0.0
        val changed = added.associateWith { scoreOf(it) + 1 } + removed.associateWith { scoreOf(it) - 1 }
        val all = uses + changed.mapValues { (_, score) -> Use(score, now) }
        val kept = all.entries.filter { it.value.score > 0 }.sortedByDescending { it.value.scoreAt(now) }
        return UnitScores(kept.take(UNITS_KEPT).associate { it.toPair() })
    }

    fun encoded(): String =
        uses.entries.joinToString("\n") { (unit, use) -> "${use.score}\t${use.last.toEpochMilli()}\t$unit" }

    companion object {
        /** Lines that it cannot read, such as those of the versions before 0.1.3, are dropped. */
        fun decoded(text: String?): UnitScores = UnitScores(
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
