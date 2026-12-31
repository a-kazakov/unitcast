package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.usualKeyOf
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The text that a button shows, and types, means its unit where it is offered. */
class ButtonsTest {
    private val engine = Engine()

    private val simple = UnitData.definitions.map { it.unit.usual.id }.distinct()

    /** Nobody can type a set of units with one button. */
    private val sets = UnitData.sets.map { it.key }.toSet()

    /** Every unit of the data, and the compound ones of the corpus and of its answers. */
    private val units: List<String> = run {
        val answered = readCorpus().mapNotNull { answer(it.query) }
        val used = answered.flatMap { it.units + it.answers.mapNotNull { shown -> shown.key } } - "" - sets
        (simple + used.map(::usualKeyOf)).distinct()
    }

    @Test
    fun `after a number the button of every unit is that unit`() {
        val words = units.associateWith { engine.wordFor(it, request(""))?.text }
        val offered = words.filterValues { it != null }

        assertEquals(
            emptyMap<String, String>(),
            offered.filter { (key, word) -> answer("5 $word")?.units != listOf(key) },
        )
        assertEquals(emptyList<String>(), simple - offered.keys)
        // A price for 100 km has no spelling after a number.
        assertTrue(units.size - offered.size < 10, "${units - offered.keys}")
        assertEquals("in", offered["inch"])
    }

    @Test
    fun `after an amount the button of every unit converts to it`() {
        val byDimension = units.groupBy { UnitData.expression(it).dimension() }
        var offered = 0
        val wrong = units.mapNotNull { key ->
            val other = byDimension.getValue(UnitData.expression(key).dimension())
                .firstNotNullOfOrNull { unit -> unit.takeIf { it != key }?.let { engine.wordFor(it, request("")) } }
                ?: return@mapNotNull null
            val amount = "5 ${other.text}"
            val word = engine.targetsAmong(sequenceOf(key), request(amount)).singleOrNull() ?: return@mapNotNull null
            offered++
            val answers = answer("$amount ${word.text}")?.answers?.map { it.key }
            if (answers?.first() == key) null else "$amount ${word.text} is $answers, not $key"
        }

        assertEquals(emptyList<String>(), wrong)
        assertTrue(offered > 1_000, "$offered of ${units.size}")
        assertEquals("in", engine.targetsAmong(sequenceOf("inch"), request("5 ft")).single().text)
    }

    private fun answer(text: String): Response.Answered? = engine.answer(request(text)) as? Response.Answered

    private fun request(text: String) = Request(text, enUs, corpusNow, corpusZone, corpusRates, Options(5))
}
