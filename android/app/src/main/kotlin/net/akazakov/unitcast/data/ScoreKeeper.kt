package net.akazakov.unitcast.data

import net.akazakov.unitcast.bindings.rankedScores
import net.akazakov.unitcast.bindings.updateScores
import java.time.Instant

/** Storage passes the current rows on every edit, including concurrent copies and undo. */
interface ScoreKeeper {
    fun ranked(stored: String, now: Instant): Map<String, Double>

    fun update(stored: String, added: Set<String>, removed: Set<String>, now: Instant): String
}

internal object CoreScores : ScoreKeeper {
    override fun ranked(stored: String, now: Instant): Map<String, Double> =
        rankedScores(stored, now.toEpochMilli()).associate { it.key to it.score }

    override fun update(stored: String, added: Set<String>, removed: Set<String>, now: Instant) =
        updateScores(stored, added.toList(), removed.toList(), now.toEpochMilli())
}
