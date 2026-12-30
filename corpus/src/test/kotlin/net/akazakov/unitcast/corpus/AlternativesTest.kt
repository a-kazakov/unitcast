package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitDefinition
import net.akazakov.unitcast.units.turning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** An amount in any unit, however small or large, has answers in other units. */
class AlternativesTest {
    @Test
    fun `every unit has other answers than the query`() {
        val kinds = UnitData.definitions.groupBy { it.unit.dimension }.values.filter { it.size >= 3 }
        val amounts = kinds.flatten().filter { it.isConvertible() }.flatMap { unit ->
            listOf("2", "2000000").map { "$it ${RealWorld.nameOf(unit.unit)}" to unit.unit.id }
        }
        val failures = amounts.mapNotNull { (query, own) ->
            val answers = (CorpusEngine.answer(query) as Response.Answered).answers
            val isGood = answers.size >= 2 && answers.none { it.key == own || it.number == "0" }
            if (isGood) null else "$query: ${answers.joinToString()}"
        }
        assertEquals(emptyList<String>(), failures)
    }

    /** Nobody knows how much of a turn a beat is. */
    private fun UnitDefinition.isConvertible(): Boolean =
        !unit.dimension.isNone || UnitData.expression(unit.id).turning() != null

    @Test
    fun `numbers that are hard to read follow the others, the base unit first`() {
        val expected = """
            2 ns | 2e-9 s · 0.002 µs
            2 s | 2,000 ms · 2,000,000 µs
            5 km | 3.11 mi · 5,468.07 yd
            2 nm | 2e-9 m · 0.002 µm
            2000000 km | 2,000,000,000 m · 1,242,742.38 mi
        """.trimIndent().lines()
        val actual = expected.map { line ->
            val count = line.split(" · ").size
            val query = line.substringBefore(" | ")
            val answers = (CorpusEngine.answer(query) as Response.Answered).answers
            "$query | " + answers.take(count).joinToString(" · ") { it.text }
        }
        assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
    }
}
