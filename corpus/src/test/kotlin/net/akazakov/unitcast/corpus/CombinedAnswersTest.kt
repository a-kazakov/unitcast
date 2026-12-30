package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.realOrNull
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitSet
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.toDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Answers in several units, for every set of units in the data. No test names a specific unit itself. */
class CombinedAnswersTest {
    private val engine = Engine()
    private val sets = UnitData.sets

    /** Where a set is the usual one for its amounts. */
    private val UnitSet.home: String get() = regions.firstOrNull() ?: enUs.region

    /** Amounts in base units of which the set needs at least two units. Each of them is the largest in turn. */
    private val amounts: List<Pair<UnitSet, String>> = sets.flatMap { set ->
        val base = UnitData.baseUnits(set.units.first().dimension).factors.singleOrNull()?.unit ?: set.units.last()
        val scale = UnitData.definitionOf(base).scale.factor
        set.units.dropLast(1).zipWithNext { larger, smaller -> sizeOf(larger) / sizeOf(smaller) }.let { ratios ->
            set.units.dropLast(1).flatMapIndexed { index, unit ->
                listOf("1.37", "2.718281828", "5.9", "11.6054").filter { number ->
                    index == 0 || Fraction.of(number.toBigDecimal()) < ratios[index - 1]
                }.map { number ->
                    val amount = Fraction.of(number.toBigDecimal()) * sizeOf(unit) / scale
                    set to "${amount.toDecimal(12).toPlainString()} ${RealWorld.nameOf(base)}"
                }
            }
        }
    }

    private fun sizeOf(unit: CatalogUnit): Fraction = UnitData.definitionOf(unit).scale.factor

    @Test
    fun `every set answers once, right after its largest unit, and the text can be typed again`() {
        val problems = amounts.mapNotNull { (set, query) ->
            val answers = answersTo(query, set.home)
            val place = answers.indexOfFirst { it.kind == Kind.Combined }
            val answer = answers.getOrNull(place)
            val difference = answer?.let { valueOf(it.text) }?.let { (it - checkNotNull(valueOf(query))).absolute() }
            val before = answers.indexOfFirst { it.key == answer?.units?.first() }
            val again = answer?.let { answersTo(it.text, set.home) }.orEmpty()
            when {
                answer == null || answers.count { it.kind == Kind.Combined } != 1 -> "$query is $answers"
                answer.units.last() != set.key -> "$query is $answer, not in ${set.key}"
                difference == null || difference > sizeOf(set.units.last()) / Fraction.of(100) -> "$query is $answer"
                place != maxOf(before, 0) + 1 -> "$query has $answer in the wrong place: $answers"
                again.any { set.key in it.units } -> "$answer repeats itself: $again"
                else -> null
            }
        }
        assertEquals(emptyList<String>(), problems)
        assertTrue(amounts.size >= 4 * sets.size)
    }

    @Test
    fun `the text of a target is that of the list`() {
        val problems = amounts.mapNotNull { (set, query) ->
            val listed = answersTo(query, set.home).first { it.kind == Kind.Combined }.text
            val asked = answersTo("$query in ${set.units.joinToString(" + ") { RealWorld.nameOf(it) }}", set.home).map {
                it.text
            }
            if (asked == listOf(listed)) null else "$query is $listed and $asked"
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `one unit is enough for a whole number of it, and nobody counts to a thousand`() {
        sets.forEach { set ->
            set.units.forEach { assertEquals(null, combined("2 ${RealWorld.nameOf(it)}", set.home), it.id) }
            val largest = set.units.first()
            // The whole numbers of the units after it make up half of any unit in the data.
            assertEquals(set.key, combined("999.5 ${RealWorld.nameOf(largest)}", set.home)?.units?.last())
            assertTrue(combined("1000.5 ${RealWorld.nameOf(largest)}", set.home)?.units?.last() != set.key, set.key)
        }
    }

    @Test
    fun `a set that the user asks for comes first, until other units are used more`() {
        sets.forEach { set ->
            val (_, query) = amounts.first { it.first === set }
            val asked = "$query in ${set.units.joinToString(" + ") { RealWorld.nameOf(it) }}"
            val uses = usesAfter(asked, times = 5)
            fun placeWith(uses: Map<String, Double>) =
                answersTo(query, set.home, uses).indexOfFirst { it.units.lastOrNull() == set.key }

            assertEquals(0, placeWith(uses), set.key)
            // Its units have more uses now, but individually they have fewer.
            assertEquals(0, placeWith(uses + set.units.associate { it.id to 6.0 }), set.key)
            assertEquals(1, placeWith(uses + (set.units.first().id to 11.0)), set.key)
            // One use never ranks it lower than no use.
            assertTrue(placeWith(usesAfter(asked, times = 1)) <= placeWith(emptyMap()), set.key)
        }
    }

    @Test
    fun `of two sets the one that the user uses more answers, and otherwise that of the region`() {
        val rivals = sets.groupBy { it.units.first().dimension }.values.filter { it.size > 1 }
        assertTrue(rivals.isNotEmpty())
        rivals.flatten().forEach { set ->
            // Each of these sets can write it.
            val query = amounts.first { it.first === set }.second
            assertEquals(set.key, combined(query, set.home)?.units?.last())
            assertEquals(set.key, combined(query, "US", mapOf(set.key to 1.0) + unitsOf(set))?.units?.last())
            assertEquals(set.key, combined(query, "GB", mapOf(set.key to 1.0) + unitsOf(set))?.units?.last())
        }
    }

    private fun unitsOf(set: UnitSet) = set.units.associate { it.id to 1.0 }

    @Test
    fun `the first answers of common queries`() {
        val expected = """
            176 cm | 5.77 ft · 5 ft 9.29 in
            75 kg | 165.35 lb · 165 lb 5.55 oz
            5.5 ft | 1.6764 m · 5 ft 6 in
            100 oz | 2.83 kg · 6.25 lb · 6 lb 4 oz
            90 min | 1.5 h · 1h30m
            100000 s | 1.16 days · 1d3h46m40s
        """.trimIndent()
        val actual = expected.lines().joinToString("\n") { line ->
            val query = line.substringBefore(" | ")
            val answers = answersTo(query, enUs.region)
            "$query | " + answers.take(answers.indexOfFirst { it.kind == Kind.Combined } + 1).joinToString(" · ")
        }
        assertEquals(expected, actual)
    }

    private fun usesAfter(query: String, times: Int): Map<String, Double> =
        (answer(query, enUs.region, emptyMap()) as Response.Answered).units.associateWith { times.toDouble() }

    private fun combined(query: String, region: String, uses: Map<String, Double> = emptyMap()): ShownAnswer? =
        answersTo(query, region, uses).singleOrNull { it.kind == Kind.Combined }

    private fun answersTo(query: String, region: String, uses: Map<String, Double> = emptyMap()): List<ShownAnswer> =
        (answer(query, region, uses) as? Response.Answered)?.answers ?: error("`$query` has no answer")

    private fun answer(query: String, region: String, uses: Map<String, Double>): Response {
        val locale = with(enUs) { LocaleData(region, decimalSeparator, groupSeparator, dateOrder, is24Hour) }
        return engine.answer(Request(query, locale, corpusNow, corpusZone, corpusRates, Options(24, favourites = uses)))
    }

    private fun valueOf(text: String): Fraction? = (RealWorld.parse(text) as? ParseResult.Success)
        ?.let { RealWorld.evaluate(it.tree) as? Evaluation.Success }
        ?.let { (it.result as? Amount)?.value?.realOrNull() }
}
