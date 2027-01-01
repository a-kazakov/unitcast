package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.usualKeyOf
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** What the query measures tells symbols like `C` apart, but not two units for the same quantity. */
class ShownUnitsTest {
    private val engine = Engine()

    private fun dimensionOf(key: String) = UnitData.expression(key).dimension()

    private fun answered(text: String, region: String): Response.Answered? {
        val locale = with(enUs) { LocaleData(region, decimalSeparator, groupSeparator, dateOrder) }
        val request = Request(text, locale, corpusNow, corpusZone, corpusRates, Options(answers = 24))
        return engine.answer(request) as? Response.Answered
    }

    @ParameterizedTest
    @ValueSource(strings = ["US", "GB"])
    fun `the unit of every answer means the same unit if it is typed, or something else than it measures`(
        region: String,
    ) {
        val shown = readCorpus().map { it.query }.distinct().flatMap { answered(it, region)?.answers.orEmpty() }
            .filter { it.unit.isNotEmpty() && it.key != null }.map { it.unit to usualKeyOf(checkNotNull(it.key)) }
            // A quotient by several units, such as USD/100 km, is typed as a division.
            .filterNot { (unit) -> unit.contains(Regex("""/\d""")) }.distinct()

        val failures = shown.mapNotNull { (unit, key) ->
            val read = answered("5 $unit", region)?.units?.singleOrNull()?.let(::usualKeyOf)
            val isClear = read == key || (read != null && dimensionOf(read) != dimensionOf(key))
            if (isClear) null else "$unit is $key, but read as $read"
        }
        assertTrue(shown.size > 100, "${shown.size}")
        assertEquals(emptyList<String>(), failures)
    }

    @ParameterizedTest
    @ValueSource(strings = ["US", "GB"])
    fun `no two answers to a query look the same`(region: String) {
        val failures = readCorpus().map { it.query }.distinct().mapNotNull { query ->
            val shown = answered(query, region)?.answers.orEmpty().map { it.label }
            if (shown.distinct().size == shown.size) null else "$query: $shown"
        }
        assertEquals(emptyList<String>(), failures)
    }
}
