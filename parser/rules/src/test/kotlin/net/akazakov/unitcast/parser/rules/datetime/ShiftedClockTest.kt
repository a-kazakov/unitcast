package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * `sunhoro` is an hour of a clock that starts to count at six. So are `sunzorko` before the number and `zorkosune`
 * after it, which are also a zork.
 */
class ShiftedClockTest {
    private val hours = listOf("0:00", "1", "unu", "3:30", "9.30", "09:00", "12", "12:30", "17:00", "17")
    private val rests = listOf("", " late", " today", " middle")

    /** Each number stands on this clock twice a day, so that a range could mean several things. */
    @Test
    fun `a range with such an hour has no answer`() {
        val clocks = listOf<(String) -> String>({ "sunhoro $it" }, { "sunzorko $it" }, { "$it zorkosune" })
        val answers = clocks.flatMap { clock ->
            hours.flatMap { first -> hours.flatMap { last -> rangesOf(first, last, clock) } }
        }
            .associateWith { InventedWorld.read(it) }
            .filterValues { meaning -> noAnswers.none(meaning::startsWith) }
            .filterNot { (query, meaning) -> isDifferenceOfAmounts(query, meaning) }
        assertEquals("", answers.toList().joinToString("\n"))
    }

    /** Two amounts with their unit can be subtracted. */
    private fun isDifferenceOfAmounts(query: String, meaning: String): Boolean =
        query.split("zorkosune").size == 3 && amounts.matches(meaning)

    @Test
    fun `a duration can still be subtracted`() {
        InventedWorld.assertMeanings(
            "sunhoro 3 early - 30 zorks" to "Dudeka 29, 2026, 9:00 early home − 30 zorks",
            "5 zorks - 1:30" to "5 zorks − (1 zork + 30 zorklets)",
            "5 zorkosune - 2 zorkosune" to "5 zorks − 2 zorks",
            "1:30 zorkosune - 1 zorkosune" to "1.5 zorks − 1 zork",
            "sunzorko 1.5 - sunzorko 1" to "1.5 zorks − 1 zork",
            "2 zorkosune 30 zorklets - 1:30" to "2 zorks + 30 zorklets − (1 zork + 30 zorklets)",
        )
    }

    private fun rangesOf(first: String, last: String, clock: (String) -> String): List<String> {
        val ends = listOf(clock(first) to clock(last), clock(first) to last, first to clock(last))
        return ends.flatMap { (start, end) ->
            rests.flatMap { rest ->
                listOf(
                    "from $start$rest to $end$rest",
                    "from $start to $end$rest",
                    "zorkages from $start to $end$rest",
                    "between $start$rest and $end",
                    "$start$rest - $end$rest",
                    "$start$rest - $end",
                    "$start-$end$rest",
                )
            }
        }
    }

    private companion object {
        val noAnswers = Reason.entries.map { "$it: " }
        val amounts = Regex("""[\d.]+ zorks? − [\d.]+ zorks?""")
    }
}
