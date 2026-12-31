package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.usualKeyOf
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.RoundingMode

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

    @Test
    fun `a parsed line keeps its meaning whatever the user prefers`() {
        val ambiguous = answered.flatMap { (query, parsed) ->
            parsed.ambiguousWords.flatMap { it.options }.distinct().map { query to listOf(it) }
        }
        val failures = ambiguous.mapNotNull { (query, preferred) ->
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
    fun `the case of a word is stronger than a preference`() {
        val gigabyte = UnitReading(UnitData.unit("gigabyte"))
        val megabits = UnitReading(
            listOf(TemplateFactor(UnitData.unit("megabit"), 1), TemplateFactor(UnitData.unit("second"), -1)),
        )
        val pound = UnitReading(UnitData.unit("GBP"))
        listOf(
            Triple("8 Gb in GB", gigabyte, "8 gigabits → gigabytes"),
            Triple("5 GB at 10 MBps in s", megabits, "5 gigabytes ÷ 10 megabytes/second → seconds"),
            Triple("5 lb", pound, "5 pounds"),
            Triple("5 pounds", pound, "5 pounds"),
        ).forEach { (query, preferred, line) ->
            assertEquals(line, treeOf(query, listOf(preferred))?.let(RealWorld::print))
        }
    }

    private fun treeOf(text: String, preferred: List<Reading>): Node? =
        (RealWorld.parse(text, preferred = preferred) as? ParseResult.Success)?.tree

    private val engine = Engine()

    private fun answer(text: String, favourites: List<String> = emptyList()): Response.Answered? =
        engine.answer(request(text, favourites)) as? Response.Answered

    private fun request(text: String, favourites: List<String>) =
        Request(text, enUs, corpusNow, corpusZone, corpusRates, Options(5, favourites = usesOf(favourites)))
}

/** The history of a user who uses these [units], the first one most. */
internal fun usesOf(units: List<String>): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to (units.size - index).toDouble() }

/** Whether this is the number [other] or, because a main answer may have more digits, rounds to it. */
private fun String.isLike(other: String): Boolean {
    val (number, rounded) = listOf(this, other).map { it.replace(",", "").replace('−', '-').toBigDecimalOrNull() }
    if (number == null || rounded == null) return this == other
    return number.setScale(rounded.scale(), RoundingMode.HALF_UP).compareTo(rounded) == 0
}
