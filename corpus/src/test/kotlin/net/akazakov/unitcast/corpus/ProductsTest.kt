package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Products and quotients of units are shown in a unit with a name, if there is one. */
class ProductsTest {
    private val engine = Engine()

    /** What somebody with an everyday history has used, the products themselves included. */
    private val everyday = usesOf(
        listOf("USD", "CHF", "kilometer", "celsius", "ampere*second", "ampere*hour", "second", "ampere"),
    )

    @Test
    fun `a product or a quotient leads with a unit that has a name`() {
        val expected = """
            1s * 3a | 3 coulombs
            1 s * 3 A | 3 coulombs
            3 A * 1 s | 3 coulombs
            2 A * 5 h | 10 Ah
            5 h * 2 A | 10 Ah
            500 mA * 3 h | 1,500 mAh
            10 W * 3 h | 30 Wh
            2 kW * 3 h | 6 kWh
            5 W * 3 s | 15 J
            3 N * 2 m | 6 J
            12 V * 2 A | 24 W
            2 V * 3 C | 6 J
            3 C / 1 s | 3 A
            1 C / 1 V | 1 farad
            12 V / 2 A | 6 Ω
            6 V / 2 ohm | 3 A
            6 J / 2 C | 3 V
            6 J / 3 V | 2 coulombs
            3 V * 2 s | 6 V·s
            100 lm / 2 m^2 | 50 lx
            100 m / 5 min | 20 m/min
        """.trimIndent().lines()
        for (uses in listOf(emptyMap(), everyday)) {
            val actual = expected.map { line ->
                line.substringBefore(" | ").let { "$it | ${answers(it, uses).first()}" }
            }
            assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
        }
    }

    @Test
    fun `a unit of the size of the product comes first, unless the user prefers another one`() {
        assertEquals("6 m/s", answers("2 m * 3 Hz").first())
        assertEquals("6 m/s", answers("2 m * 3 Hz", everyday).first())
        assertEquals("2,000 W", answers("1000 V * 2 A").first())
    }

    @Test
    fun `a product is not shown next to the unit that names it`() {
        for (uses in listOf(emptyMap(), everyday)) {
            assertEquals(listOf("3 coulombs", "0.83 mAh", "0.000833 Ah"), answers("1 s * 3 A", uses))
            assertEquals(listOf("10 Ah", "10,000 mAh", "36,000 coulombs"), answers("2 A * 5 h", uses))
        }
    }

    @Test
    fun `a temperature has no multiples, so another meaning of the word is taken`() {
        assertEquals("20 coulombs × 2", (answer("20 C * 2") as Response.Answered).parsed.text)
        assertEquals("20 degrees Celsius + 5 degrees Celsius", (answer("20 C + 5 C") as Response.Answered).parsed.text)
        assertEquals("60 °C", answers("20 °C/min * 3 min").first())
        listOf("20 °C * 2", "2 * 70 °F", "20 °C / 2 V", "10% of 20 °C", "20 °C + 10%", "sqrt(20 °C)", "-(20 °C + 5 °C)")
            .forEach { assertEquals(Reason.IncompatibleUnits, (answer(it) as Response.NotUnderstood).error.reason, it) }
    }

    @Test
    fun `a meaning that cannot be calculated is not offered`() {
        val options = (answer("3 C / 1 s") as Response.Answered).alternatives.single().options

        assertEquals(
            listOf("coulomb", "cup", "light-speed"),
            options.map { (it.reading as UnitReading).factors.single().unit.id },
        )
    }

    private fun answers(query: String, uses: Map<String, Double> = emptyMap()): List<String> =
        (answer(query, uses) as Response.Answered).answers.map { it.text }

    private fun answer(query: String, uses: Map<String, Double> = emptyMap()): Response =
        engine.answer(Request(query, enUs, corpusNow, corpusZone, corpusRates, Options(5, favourites = uses)))
}
