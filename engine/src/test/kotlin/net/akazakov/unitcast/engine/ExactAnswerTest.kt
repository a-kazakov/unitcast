package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ExactAnswerTest {
    private val engines = listOf("en", "de").associateWith { Engine(listOf(it, "en").distinct()) }
    private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.7")))

    private fun answer(query: String, language: String = "en", options: Options = Options(8)): ShownAnswer =
        answers(query, language, options).first()

    private fun answers(query: String, language: String = "en", options: Options = Options(8)): List<ShownAnswer> {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, options)
        return checkNotNull(engines.getValue(language).answer(request) as? Response.Answered) { query }.answers
    }

    private fun assertExact(vararg forms: Pair<String, String?>) =
        assertEquals(forms.toList(), forms.map { (query, _) -> query to answer(query).exact?.text })

    private fun assertNone(vararg queries: String) = assertExact(*queries.map { it to null }.toTypedArray())

    @Test
    fun `a rounded answer has its exact form`() = assertExact(
        "cos(30 deg)" to "√3/2",
        "sin(45 deg)" to "√2/2",
        "tan(60 deg)" to "√3",
        "sqrt(8)" to "2√2",
        "1/3 + 1/2" to "5/6",
        "atan(1) in radians" to "π/4 rad",
        "acos(1/2) in radians" to "π/3 rad",
    )

    @Test
    fun `an answer in several units has it if only one of them is left`() {
        assertExact("20 s in min" to "1/3 min", "20 s in h+min" to "1/3 min", "-20 s in h+min" to "−1/3 min")
        assertNone("2 h 20 s in h+min", "1/3 min in h+min", "90 min in h+min")
        assertEquals("0.33 min", answer("20 s in h+min").text)
        // Without a sign, "pie" is another word.
        assertEquals(answer("2 * pi * e").text, answer("2πe").text)
    }

    private fun digitsOf(query: String) = answer(query).preciseCopies().last().text

    @Test
    fun `its copy means the same number wherever it is pasted`() {
        val roots = listOf("sin(45 deg)", "cos(30 deg)", "440 Hz / 2^(9/12)", "sqrt(60)")
        val copies = (roots + "exp(1)*pi*2" + "acos(1/2) * sqrt(2)" + "pi^2*sqrt(8)").associateWith { query ->
            answer(query).copies.single { it.way == AnswerCopy.Way.Exact }.text
        }
        assertEquals(listOf("√2/2", "√3/2", "220∜2", "2√15", "2πe", "π√2/3", "2π²√2"), copies.values.toList())
        copies.forEach { (query, copy) ->
            assertEquals(digitsOf(query), digitsOf(copy), copy)
            assertEquals(digitsOf("($query) * 3"), digitsOf("$copy * 3"), copy)
        }
    }

    @Test
    fun `it is written as people write it`() = assertExact(
        "-cos(30 deg)" to "−√3/2",
        "1/sqrt(2)" to "√2/2",
        "cbrt(16)" to "2∛2",
        "sqrt(sqrt(8))" to "∜8",
        "tau/2" to "π",
        "pi^2/6 * 2" to "π²/3",
        "acos(-1/2) in rad" to "2π/3 rad",
        // One divisor for the sum if its parts have the same one.
        "phi^2" to "(3 + √5)/2",
        "sin(18 deg)" to "(√5 − 1)/4",
        "cos(15 deg)" to "(√6 + √2)/4",
        "tan(15 deg)" to "2 − √3",
        "asin(1/2) + 1" to "1 + π/6",
        "1 + pi/2 - 1/3" to "2/3 + π/2",
    )

    @Test
    fun `units that cancel out and percents have exact values too`() = assertExact(
        "2 h / 45 min" to "8/3",
        "10% * 1/3" to "1/30",
        "1/300 in %" to "1/3%",
        "30 deg + 15 deg in rad" to "π/4 rad",
        "sin(1 deg * 60)" to "√3/2",
        "cos(1/12 turn in rad)" to "√3/2",
    )

    /** Which forms are short enough to help, as numbers and with units. */
    @Test
    fun `the size of a form decides, whatever it measures`() {
        assertExact(
            "1 ft in yd" to "1/3 yd",
            "5 ft in yd" to "5/3 yd",
            "1/3 + 2/9" to "5/9",
            "1/2 + 5/12" to "11/12",
            "3 - 2/3" to "7/3",
            "3 + 1/3" to "10/3",
            "1/64 usd + 2 usd - $2" to "1/64 USD",
            "4 sqrt(3 * 5)" to "4√15",
            "4 pi / 2" to "2π",
            "1 deg in rad" to "π/180 rad",
            "25 deg in rad" to "5π/36 rad",
            "50 tau" to "100π",
            "phi" to "(1 + √5)/2",
            "45 deg to rad" to "π/4 rad",
            "180 deg to rad" to "π rad",
            "100 deg in radians" to "5π/9 rad",
            "1 turn in rad" to "2π rad",
            "60 rpm in rad/s" to "2π rad/s",
        )
        assertNone(
            "6 + 2/3", "14 + 2/7", "3 + 1/7", "38 - 2/9", "1/127 + 4/127", "1 - 24/37", "37 deg in rad",
            "13 sqrt(7 * 11)", "1 mm in inches", "20 F in C", "100 rad to deg", "1 mile in km", "5 m in ft",
            "20 usd in eur", "1 lb in kg",
        )
    }

    @Test
    fun `every kind of unit has one`() = assertExact(
        "1/3 cup + 1/4 cup in cup" to "7/12 cups",
        "$3 + $1/3" to "10/3 USD",
        "2 C - 5/3 C in C" to "1/3 °C",
        "1 C + 3 F in C" to "8/3 °C",
        "1 km/h in m/s" to "5/18 m/s",
        "3 s in Hz" to "1/3 Hz",
        "1 eur in usd" to "10/7 USD",
        "2 usd / 3 h in usd/h" to "2/3 USD/h",
        "e m in cm" to "100e cm",
    )

    @Test
    fun `an angle has one in the unit of the user, and without a target`() {
        val radians = Options(8, favourites = mapOf("radian" to 50.0))
        assertEquals("π/4 rad", answer("45 deg", options = radians).exact?.text)
    }

    @Test
    fun `e is carried like pi`() {
        assertExact("e + e" to "2e", "exp(1) / 2" to "e/2", "exp(2)" to "e²", "2 e pi * 3" to "6πe")
        assertNone("e/2", "2e", "e^2", "sqrt(e)", "2^e", "ln(2) * e", "1/e + 1")
    }

    @Test
    fun `an answer without rounding has no other form`() =
        assertNone("0.1 + 0.2", "10/4", "1/3 + 1/6", "sqrt(2)^2", "sin(30 deg)", "round(10/3)", "tan(90 deg)")

    @Test
    fun `a form that repeats the query is left out`() = assertNone(
        "100/7", "355/113", "22/7", "-1/3", "2pi/3", "2pi^2", "sqrt(3)/2", "(1 + sqrt(5))/2", "sqrt(2)", "pi",
        "355/113 - pi", "2/3 * 1", "pi/4 rad in rad", "1/3 ft in ft", "1 ft / 3 in ft", "1/3%",
        "1/3 mi per hour in mph", "∜2", "220∜2", "∛2", "root(2, 3)",
    )

    @Test
    fun `a number that is only close to a known one has none`() = assertNone(
        "0.8660254038 * 1",
        "0.866025403784438646763723 * 1",
        "cos(30.0000001 deg)",
        "cos(29.999999999999 deg)",
        "acos(0.5000000001) in rad",
        "sin(1)",
        "sin(1)^2 + cos(1)^2 + 1/3",
        "ln(2)/2",
    )

    @Test
    fun `a decimal exponent is a root of a huge degree and has none`() {
        assertNone("2^0.3333333333", "10^0.3010299957", "2^0.001", "pi^0.3333333333", "2^(1/97) * 3^(1/89) * 5^(1/83)")
        assertExact("(2^(1/6))^3" to "√2")
    }

    @Test
    fun `a long form is left out`() = assertNone(
        "1000/7 * 3",
        "1/1001 + 1/3",
        "sqrt(1001) * 2",
        "sqrt(2) + sqrt(3) + sqrt(5)",
        "2^(1/5)",
        "pi^4 * 2",
        "3/(2 * pi) * 5",
        "10^300/7",
    )

    @Test
    fun `an answer that is not one number has none`() = assertNone(
        "5 ft / 3 in ft+in",
        "sqrt(-8)",
        "255/7 in hex",
        "3 pm + 1/3 h",
        "now + 1/3 day",
        "60 dB in dB",
    )

    @Test
    fun `it is the same in all languages`() {
        val exact = answer("1/3 + sqrt(8)", "de").exact
        assertEquals("1/3 + 2√2", exact?.text)
    }

    @Test
    fun `a way of its own copies it, without the unit`() {
        fun exactCopies(query: String) = answer(query).copies.filter { it.way == AnswerCopy.Way.Exact }.map { it.text }
        val copies = answer("cos(30 deg)").copies
        assertEquals(listOf(AnswerCopy.Way.Number, AnswerCopy.Way.Exact), copies.map { it.way })
        assertEquals(listOf("0.8660254038", "√3/2"), copies.map { it.text })
        assertEquals(listOf("π/4"), exactCopies("45 deg to rad"))
        assertEquals(listOf("-√3/2"), exactCopies("-cos(30 deg)"))
        assertEquals(listOf("(√5 - 1)/4"), exactCopies("sin(18 deg)"))
        assertEquals(emptyList<String>(), exactCopies("1 mile in km"))
    }

    @Test
    fun `only the main answer has one`() {
        val answers = answers("1/3 cup + 1/4 cup")
        assertTrue(answers.size > 1)
        assertTrue(answers.drop(1).all { it.exact == null })
    }
}
