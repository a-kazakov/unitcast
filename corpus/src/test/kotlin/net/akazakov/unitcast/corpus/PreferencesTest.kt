package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.usualKeyOf
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.RoundingMode

/** That many uses put every reading first. */
private const val OFTEN = 20.0

/** The units that a user prefers choose between readings, but they break nothing. */
class PreferencesTest {
    private val answered = readCorpus().filter { it.id !in disputedRows }
        .mapNotNull { row -> (RealWorld.parse(row.query) as? ParseResult.Success)?.let { row.query to it } }

    @Test
    fun `a query keeps its meaning after its own units were used`() {
        val failures = answered.mapNotNull { (query, _) ->
            val first = answer(query) ?: return@mapNotNull null
            val again = answer(query, first.units.reversed())
            if (again?.parsed?.text == first.parsed.text) null else "`$query` is ${again?.parsed?.text}"
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `every unit that a query can leave behind may follow another query`() {
        val used = answered.flatMap { (query, _) -> answer(query)?.units.orEmpty() }.distinct()
        assertTrue(listOf("/day", "USD/month", "nautical-mile").all { it in used }, "$used")
        listOf("5 km", "5 per day", "90 degrees", "50 USD/h").forEach { query ->
            val amount = checkNotNull(answer(query, used))
            used.filter(amount::convertsTo).forEach { engine.wordFor(it, request("", used)) }
        }
    }

    @Test
    fun `a preference is stronger than the region`() {
        listOf(
            Triple("\$100 in EUR", "AUD", "100 AUD → EUR"),
            Triple("5 gal in liters", "imperial-gallon", "5 imperial gallons → liters"),
        ).forEach { (query, used, line) -> assertEquals(line, answer(query, listOf(used))?.parsed?.text) }
    }

    @Test
    fun `a unit that is offered after a query converts its result`() {
        var offered = 0
        val failures = answered.map { it.first }.distinct().flatMap { query ->
            val before = answer(query)?.answers.orEmpty()
            val request = request(query, emptyList())
            val keys = before.mapNotNull { it.key }.map(::usualKeyOf).distinct()
            engine.targetsAmong(keys.asSequence(), request).toList().mapNotNull { word ->
                offered++
                val after = answer("$query ${word.text}")?.answers.orEmpty().firstOrNull()
                val expected = before.first { answer -> answer.key?.let(::usualKeyOf) == word.key }
                val isSame = after?.key?.let(::usualKeyOf) == word.key && after.number.isLike(expected.number)
                if (isSame) null else "`$query ${word.text}` is ${after?.text}, not ${expected.text}"
            }
        }
        assertEquals(emptyList<String>(), failures)
        assertTrue(offered > 1_000, "$offered")
    }

    /** Every reading of an ambiguous word in a query of the corpus. */
    private val ambiguous = answered.flatMap { (query, parsed) ->
        parsed.ambiguousWords.flatMap { it.options }.distinct().map { query to it }
    }

    @Test
    fun `a parsed line keeps its meaning after one use of any reading`() {
        val failures = ambiguous.mapNotNull { (query, reading) ->
            val preferred = listOf(reading)
            val tree = treeOf(query, preferred)
                ?: return@mapNotNull "`$query` is ${RealWorld.parse(query, preferred = preferred)} with $preferred"
            val line = RealWorld.print(tree)
            val again = treeOf(line, preferred)
            if (again != null && RealWorld.areSame(again, tree)) null else "`$query` prints `$line` with $preferred"
        }
        assertTrue(ambiguous.size > 100, "${ambiguous.size}")
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a parsed line that is typed again means the same whatever the habits are`() {
        val failures = ambiguous.mapNotNull { (query, reading) ->
            val habits = Options(1, favourites = mapOf((keyOf(reading) ?: return@mapNotNull null) to OFTEN))
            val line = answer(query, habits)?.parsed?.text ?: return@mapNotNull null
            val (tree, again) = listOf(query, line).map { treeOf(it, listOf(reading), OFTEN) }
            val isSame = tree != null && again != null && RealWorld.areSame(tree, again)
            if (isSame) null else "`$query` prints `$line`, which is ${again?.let(RealWorld::print)} with $reading"
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a parsed line that is typed again means the same after one use of a unit that a name in it can mean`() {
        var habits = 0
        val failures = answered.map { it.first }.distinct().flatMap { query ->
            val line = answer(query)?.parsed?.text.orEmpty()
            val words = (RealWorld.parse(line) as? ParseResult.Success)?.ambiguousWords.orEmpty()
            words.flatMap { it.options }.distinct().mapNotNull { reading ->
                val key = keyOf(reading) ?: return@mapNotNull null
                habits++
                differenceOf(query, Options(1, favourites = mapOf(key to 1.0)), listOf(reading))
            }
        }
        assertEquals(emptyList<String>(), failures)
        assertTrue(habits > 100, "$habits")
    }

    @Test
    fun `a parsed line that is typed again keeps every meaning that the user has picked`() {
        var picks = 0
        val failures = answered.map { it.first }.distinct().flatMap { query ->
            answer(query)?.alternatives.orEmpty().flatMap { word ->
                word.options.mapNotNull { option ->
                    picks++
                    differenceOf(query, Options(1, choices = listOf(ReadingChoice(word.span, option.reading))))
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
        assertTrue(picks > 100, "$picks")
    }

    /** What is wrong with the parsed line of the [query] if the same user, who prefers [preferred], types it again. */
    private fun differenceOf(query: String, options: Options, preferred: List<Reading> = emptyList()): String? {
        val line = answer(query, options)?.parsed?.text ?: return null
        val tree = treeOf(query, preferred, choices = options.choices)
        val again = treeOf(line, preferred)
        val isSame = tree != null && again != null && RealWorld.areSame(tree, again)
        val habits = options.choices.map { it.reading } + preferred
        return if (isSame) null else "`$query` prints `$line`, which is ${again?.let(RealWorld::print)} with $habits"
    }

    private fun answer(query: String, options: Options) =
        engine.answer(Request(query, enUs, corpusNow, corpusZone, corpusRates, options)) as? Response.Answered

    /** The key of a [reading] in a history, or `null` if it is a number of units. */
    private fun keyOf(reading: Reading): String? = when (reading) {
        is ZoneReading -> "@${reading.name}"

        is WordReading -> "~${reading.id}"

        is UnitReading ->
            UnitExpression(reading.factors.map { UnitFactor(it.unit, it.exponent, Span(0, 0)) }).key()
                .takeIf { reading == UnitReading(reading.factors) }
    }

    /** The money of the second word is a part of that of one reading only. */
    @Test
    fun `a habit that fits nothing changes nothing`() {
        val egyptian = UnitReading(UnitData.unit("EGP"))
        val lines = listOf(1.0, OFTEN).map { treeOf("5 pounds 50 pence", listOf(egyptian), it)?.let(RealWorld::print) }
        assertEquals(List(2) { "5 GBP + 50 pence" }, lines)
    }

    @Test
    fun `the case of a word is stronger than one use, and weaker than many`() {
        val gigabyte = UnitReading(UnitData.unit("gigabyte"))
        val megabits = UnitReading(
            listOf(TemplateFactor(UnitData.unit("megabit"), 1), TemplateFactor(UnitData.unit("second"), -1)),
        )
        val pound = UnitReading(UnitData.unit("GBP"))
        listOf(
            // Half of 3 + uses against 3 for the case that is written.
            Case("8 Gb in GB", gigabyte, "8 gigabits → gigabytes", "8 gigabytes → gigabytes"),
            Case(
                "5 GB at 10 MBps in s",
                megabits,
                "5 gigabytes ÷ 10 megabytes/second → seconds",
                "5 gigabytes ÷ 10 megabits/second → seconds",
            ),
            Case("5 pounds", pound, "5 pounds", "5 GBP"),
            // The money has no such name.
            Case("5 lb", pound, "5 pounds", "5 pounds"),
        ).forEach { (query, preferred, once, often) ->
            val lines = listOf(1.0, OFTEN).map { treeOf(query, listOf(preferred), it)?.let(RealWorld::print) }
            assertEquals(listOf(once, often), lines)
        }
    }

    /** The parsed line of a [query] for a user who has used the [preferred] reading [once], or [often]. */
    private data class Case(val query: String, val preferred: Reading, val once: String, val often: String)

    private fun treeOf(
        text: String,
        preferred: List<Reading>,
        times: Double = 1.0,
        choices: List<ReadingChoice> = emptyList(),
    ): Node? =
        (RealWorld.parse(text, preferred = preferred, times = times, choices = choices) as? ParseResult.Success)?.tree

    private val engine = Engine()

    private fun answer(text: String, favourites: List<String> = emptyList()): Response.Answered? =
        engine.answer(request(text, favourites)) as? Response.Answered

    private fun request(text: String, favourites: List<String>) =
        Request(text, enUs, corpusNow, corpusZone, corpusRates, Options(5, favourites = usesOf(favourites)))
}

/** The history of a user who has used the last of these [units] twice, the one before it four times, and so on. */
internal fun usesOf(units: List<String>): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to 2.0 * (units.size - index) }

/** Whether this is the number [other] or, because a main answer may have more digits, rounds to it. */
private fun String.isLike(other: String): Boolean {
    val (number, rounded) = listOf(this, other).map { it.replace(",", "").replace('−', '-').toBigDecimalOrNull() }
    if (number == null || rounded == null) return this == other
    return number.setScale(rounded.scale(), RoundingMode.HALF_UP).compareTo(rounded) == 0
}
