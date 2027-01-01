package net.akazakov.unitcast.engine

import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates =
    ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8"), "CAD" to BigDecimal("1.25")))

private val defaultNow = Instant.parse("2026-12-30T05:36:00Z")

/** The history of a user who uses these [units], the first one most. */
private fun usesOf(vararg units: String): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to (3 * (units.size - index)).toDouble() }

class EngineTest {
    private val engine = Engine()

    @Test
    fun `an answer comes with the parsed line and its spans`() {
        val response = answered("8 oz in liters")

        assertEquals("8 US fluid ounces → liters", response.parsed.text)
        assertEquals("0.24 L", response.answers.first().text)
        assertEquals("liter", response.answers.first().key)
        assertTrue(response.parsed.segments.any { it.source == Span(2, 4) })
    }

    @Test
    fun `another reading of a word can be chosen`() {
        val word = answered("8 oz").alternatives.single()
        val other = word.options.first { it.reading != word.selected }
        val response = answered("8 oz", Options(1, choices = listOf(ReadingChoice(word.span, other.reading))))

        assertEquals("8 ounces", answered("8 oz").parsed.text)
        assertEquals("8 US fluid ounces", response.parsed.text)
        assertEquals(Span(2, 4), word.span)
    }

    @Test
    fun `a dollar is the local one`() {
        val canada = Options(5, local = setOf("CAD"))

        assertEquals("100.00 USD", answer("$100 in USD").main())
        assertEquals("80.00 USD", answer("$100 in USD", canada).main())
        assertEquals("80.00 USD", answer("100 dollars in USD", canada).main())
        assertEquals("100.00 USD", answer("100 US dollars in USD", canada).main())
        assertEquals("20.00 USD", answer("25 cents * 100 in USD", canada).main())
    }

    @Test
    fun `the number of answers and the favourites are up to the caller`() {
        assertEquals(1, answered("5 km", Options(1)).answers.size)
        assertEquals("16.4 ft", answered("5 m", Options(3)).answers.first().text)
        assertEquals("5.47 yd", answered("5 m", Options(3, favourites = usesOf("yard"))).answers.first().text)
    }

    @Test
    fun `the units of a target count once each, in the query and in the answer`() {
        val response = answered("5 ft to ft+in", Options(5, favourites = usesOf("yard")))
        val answer = response.answers.single()

        assertEquals(listOf("foot", "inch", "foot+inch"), response.units)
        assertEquals(listOf("foot"), answer.units)
        assertEquals(Kind.Combined, answer.kind)
        assertEquals("5 ft", answer.text)
        assertFalse(response.convertsTo("yard"))
        assertEquals(listOf("foot", "inch", "foot+inch"), answered("176 cm to ft+in").answers.single().units)
        // These two are no set of the data.
        assertEquals(listOf("mile", "foot"), answered("2 miles in mi+ft").units)
    }

    @Test
    fun `a set of units is no unit that a button can type`() {
        val history = Options(5, favourites = usesOf("foot+inch", "foot"))

        assertFalse(answered("176 cm", history).convertsTo("foot+inch"))
        assertEquals("5 ft 9.29 in", answered("176 cm", history).answers.first().text)
    }

    @Test
    fun `the numbers of several units are written as in the locale`() {
        val germany = LocaleData("DE", ',', '.', DateOrder.DayFirst)

        assertEquals("5 ft 9,29 in", answer("176 cm to ft+in", locale = germany).main())
        assertEquals("5.280 ft", answer("1 mile to ft+in", locale = germany).main())
    }

    @Test
    fun `an answer says where the numbers of its amounts are`() {
        fun numbersOf(query: String): Map<String, List<String>> = answered(query).answers
            .associate { answer -> answer.text to answer.numbers.map { answer.text.substring(it.start, it.end) } }
        assertEquals(mapOf("5 ft 9.29 in" to listOf("5", "9.29")), numbersOf("176 cm to ft+in"))
        assertEquals(mapOf("−5 ft 9.29 in" to listOf("−5", "9.29")), numbersOf("-176 cm to ft+in"))
        assertEquals(mapOf("27h46m40s" to listOf("27", "46", "40")), numbersOf("100000 s to h+m+s"))
        assertEquals(listOf("226.8"), numbersOf("8 oz")["226.8 g"])
        // No amounts: a plain number, a formula, a time and a phrase.
        listOf("2 + 2", "e^(i*pi)", "(3 + 4i) * 2", "3 pm Tokyo in UTC", "in 7 days").forEach { query ->
            val answer = answered(query).answers.first()
            assertEquals(emptyList<Span>(), answer.numbers, answer.text)
        }
    }

    @Test
    fun `an answer in several units has their symbols, whatever these mean to the user alone`() {
        val britain = LocaleData("GB", '.', ',', DateOrder.DayFirst)
        val fluid = Options(1, favourites = usesOf("fluid-ounce"))
        val query = "1.5 US gallons to US gallons + US pints"

        assertEquals("1 US gal 4 US pt", answer(query).main())
        assertEquals("1 US gal 4 US pt", answer(query, locale = britain).main())
        assertEquals("−1 US gal 4 US pt", answer("-$query", locale = britain).main())
        assertEquals("1 US gallon + 4 US pints", answer("1 US gal 4 US pt", locale = britain).line())
        assertEquals("3.53 oz", answer("100 g to lb+oz").main())
        assertEquals("3.53 oz", answer("100 g to lb+oz", fluid).main())
        assertEquals("3.53 oz avdp", answer("3.53 oz avdp", fluid).line())
        assertEquals("100.07 g", answer("3.53 oz avdp to g", fluid).main())
        assertEquals("2 lb 3.27 oz", answer("1000 g to lb+oz", fluid).main())
    }

    @Test
    fun `a target is the only answer`() {
        assertEquals(listOf("1.25 USD"), texts("1 EUR in usd"))
        assertEquals(listOf("8.04672 km"), texts("5 miles km"))
        assertEquals(listOf("1798608960"), texts("now in unix"))
        assertEquals(listOf("December 30, 2026, 5:36 am UTC"), texts("now in UTC"))
    }

    @Test
    fun `a clock with 24 hours is everywhere, and its line gives the same answers`() {
        val locale = LocaleData("US", '.', ',', DateOrder.MonthFirst, is24Hour = true)
        val lines = mapOf(
            "6 pm UTC in Tokyo" to "18:00 UTC → Tokyo",
            "12:05 am" to "0:05 Pacific",
            "noon" to "12:00 Pacific",
            "11:59:30 pm" to "23:59:30 Pacific",
        )
        lines.forEach { (query, line) ->
            val response = answer(query, locale = locale) as Response.Answered

            assertEquals(line, response.parsed.text.substringAfter("2026, "))
            val times = response.answers.map { it.text }
            assertTrue(times.none { " am " in it || " pm " in it }) { "$times" }
            assertEquals(
                times,
                (answer(response.parsed.text, locale = locale) as Response.Answered).answers.map { it.text },
            )
        }
        assertEquals("December 30, 2026, 5:36 UTC", answer("now in UTC", locale = locale).main())
        assertEquals(texts("6 pm UTC"), texts("18:00 UTC"), "both can be typed on any clock")
    }

    @Test
    fun `a fraction of a second is nowhere`() {
        val response = answered("December 30, 2026, 9:06:46.816181 am UTC")

        assertEquals("December 30, 2026, 9:06:46 am UTC", response.parsed.text)
        assertEquals("December 30, 2026, 1:06:46 am Pacific", response.answers.first().text)
        assertEquals("1798621606", response.answers.last().text)
        assertEquals(listOf("1798608960"), texts("now in unix", Instant.parse("2026-12-30T05:36:00.999Z")))
        assertEquals("December 29, 2026, 9:36 pm Pacific", texts("now + 0.4 s").first())
    }

    @Test
    fun `nautical miles are the second reading of nm`() {
        val word = answered("20 nm").alternatives.single()
        val other = word.options.first { it.reading != word.selected }

        assertEquals("20 nanometers", answered("20 nm").parsed.text)
        assertEquals(
            "20 nautical miles",
            answered("20 nm", Options(1, choices = listOf(ReadingChoice(word.span, other.reading)))).parsed.text,
        )
    }

    @Test
    fun `the parsed line states what the value relies on`() {
        listOf(
            "20 EUR/mo" to "20 EUR/30 days",
            "3 months in days" to "3 × 30 days → days",
            "2.5 usd/h * 1 year" to "2.5 USD/hour × 365 days",
            "usd/day in usd/mo" to "1 USD/day → USD/30 days",
            "(20 EUR + 10 usd)/mo eur/mo" to "(20 EUR + 10 USD)/30 days → EUR/30 days",
            "10 USD / 1 year" to "10 USD/365 days",
            "sqrt(2) months" to "sqrt(2) × 30 days",
            "Jan 31 + 1 month" to "January 31, 2027 + 1 month",
            "Jan 31 + 1.5 months" to "January 31, 2027 + (1 month + 15 days)",
            "Jan 31 + 1/52 year" to "January 31, 2027 + (90 ÷ 13) days",
            "Jan 31 + (0.5 month + 0.5 month)" to "January 31, 2027 + (0.5 months + 0.5 months)",
            "Jan 31 - 3 * 0.5 month" to "January 31, 2027 − (1 month + 15 days)",
            "Jan 31 + (1.5 months + 2 days)" to "January 31, 2027 + (1 month + 17 days)",
            "log(100)" to "log10(100)",
            "stdev(1, 2)" to "sample stdev(1, 2)",
            "asin(1)" to "asin(1)",
        ).forEach { (query, line) ->
            assertEquals(line, answered(query).parsed.text)
            assertEquals(line, answered(line).parsed.text)
            if (query.startsWith("Jan")) assertEquals(texts(query), texts(line))
        }
        assertEquals("20.00 EUR/mo", texts("20 EUR/mo + 0 EUR/mo").first())
    }

    @Test
    fun `a rate of one dimension is not a plain number`() {
        assertEquals("60 g", texts("(10 g + 2 g)/kg in 5 kg").first())
        assertEquals("10.5 h", texts("1 hour 30 min per day in 7 days").first())
    }

    @Test
    fun `a letter after the degrees is the scale`() {
        listOf("100 degrees F", "100 ° F", "100 deg F").forEach { assertEquals("37.78 °C", texts(it).first()) }
        assertEquals("212 °F", texts("100 degrees C").first())
    }

    @Test
    fun `a length has the decimal separator of the locale`() {
        val germany = LocaleData("DE", ',', '.', DateOrder.DayFirst)
        val line = "20 EUR/(365,2425/12 days) → USD/365,25 days"

        val year = (answer("1 year", locale = germany) as Response.Answered).alternatives.single()

        assertEquals(line, (answer(line, locale = germany) as Response.Answered).parsed.text)
        assertEquals("365,25 days", year.options[2].name)
    }

    @Test
    fun `each answer in months, years or so says how long they are, also next to their full name`() {
        for (query in listOf("1 year in months", "3650 days in decades")) {
            val answers = answered(query).answers

            assertTrue(answers.size > 1, query)
            answers.forEach { assertTrue(it.label.contains("days"), "$query: ${it.label}") }
            assertEquals(answers.size, answers.distinctBy { it.label }.size, query)
        }
    }

    @Test
    fun `a sum of several currencies is in the first of them`() {
        assertEquals("28.00 EUR/mo", texts("(20 EUR + 10 USD)/mo").first())
        assertEquals("28.00 EUR", texts("20 EUR + 10 USD").first())
        assertEquals("35.00 USD", texts("10 USD + 20 EUR").first())
        assertEquals("36.00 EUR", texts("20 EUR + 25 CAD").first())
    }

    @Test
    fun `an inverse function returns an angle`() {
        assertEquals(listOf("90°"), texts("asin(1) deg"))
        assertEquals(listOf("30"), texts("round(asin(0.5) * 180 / pi)"))
    }

    @Test
    fun `an amount in several units is also shown in one of them`() {
        listOf("40deg21m3s", "40 deg 21 min 3 sec", "40°21'3\"").forEach { assertEquals("40.3508°", texts(it).first()) }
        assertEquals("−40.3508°", texts("-40°21'3\"").first())
        assertEquals("1.6002 m", texts("5 ft 3 in").first())
        assertTrue("5.25 ft" in texts("5 ft 3 in"))
    }

    @Test
    fun `the user decides about the unit of an angle that the query leaves open`() {
        val degrees = Options(5, favourites = usesOf("kilometer", "degree", "radian"))
        val radians = Options(5, favourites = usesOf("radian", "degree"))
        fun shown(text: String, options: Options = Options(5)) =
            answered(text, options).let { "${it.parsed.text} = ${it.answers.first().text}" }

        listOf(
            Triple("atan(10)", "atan(10) = 1.471127674 rad", "atan(10) = 84.29°"),
            Triple("sin(30)", "sin(30 radians) = −0.9880316241", "sin(30 degrees) = 0.5"),
            Triple("sin 30", "sin(30 radians) = −0.9880316241", "sin(30 degrees) = 0.5"),
            Triple("asin(0.5) + 1", "(asin(0.5) → radians) + 1 = 1.523598776", "(asin(0.5) → degrees) + 1 = 31"),
        ).forEach { (query, inRadians, inDegrees) ->
            val lines = listOf(shown(query), shown(query, radians), shown(query, degrees))
            assertEquals(listOf(inRadians, inRadians, inDegrees), lines)
        }
        listOf(
            "sin(pi/2)" to "sin((pi ÷ 2) radians) = 1",
            "sin(2pi/4)" to "sin((2 × pi ÷ 4) radians) = 1",
            "sin(tau/4)" to "sin((tau ÷ 4) radians) = 1",
            "asin(0.5) * 180 / pi" to "(asin(0.5) → radians) × 180 ÷ pi = 30",
            "tau to deg" to "tau radians → degrees = 360°",
            "pi to rad" to "pi radians → radians = 3.141592654 rad",
            "25 to deg" to "25 radians → degrees = 1,432.39°",
            "25 to rad" to "25 degrees → radians = 0.436332313 rad",
        ).forEach { (query, answer) ->
            assertEquals(List(3) { answer }, listOf(shown(query), shown(query, radians), shown(query, degrees)))
        }
    }

    @Test
    fun `an angle without a unit is in the same one whatever its number is`() {
        val degrees = Options(5, favourites = usesOf("degree", "radian"))
        val queries = listOf("asin(1)", "asin(0.5)", "atan(10)", "atan(0.001)", "-atan(1)", "atan(10) / 2")

        assertEquals(List(queries.size) { "rad" }, queries.map { answered(it).answers.first().unit })
        assertEquals(List(queries.size) { "°" }, queries.map { answered(it, degrees).answers.first().unit })
    }

    @Test
    fun `a unit that people use is not hidden by another one that only moves the decimal point`() {
        for (price in listOf("2.79", "3", "3.49", "4.10", "5")) {
            assertTrue("USD/L" in answered("$$price/gal").answers.take(3).map { it.unit }, price)
        }
    }

    @Test
    fun `an angle without a unit can be in every unit of angles, but only once in those of the same size`() {
        val names = listOf("radians", "degrees", "gradians", "arcminutes", "arcseconds", "turns")

        listOf("100 to deg", "sin(30)", "45 deg + 1", "round(atan(1))").forEach { query ->
            val menu = answered(query).alternatives.last()
            assertEquals(names, menu.options.map { it.name }, query)
        }
        val menu = answered("100 to deg").alternatives.single()
        assertEquals(names, menu.options.map { it.name })
        val picked = menu.options.map { option ->
            val options = Options(1, choices = listOf(ReadingChoice(menu.span, option.reading)))
            answered("100 to deg", options).answers.single().text
        }
        assertEquals(listOf("5,729.58°", "100°", "90°", "1.67°", "0.0278°", "36,000°"), picked)
    }

    @Test
    fun `of units of the same size the menu of an angle has the one that is used more, or that is chosen`() {
        fun names(query: String, uses: Map<String, Double>) =
            answered(query, Options(5, favourites = uses)).alternatives.last().options.map { it.name }
                .filter { it == "turns" || it == "revolutions" }

        assertEquals(listOf("turns"), names("sin(30)", usesOf("turn", "revolution")))
        assertEquals(listOf("revolutions"), names("sin(30)", usesOf("revolution", "turn")))
        assertEquals(listOf("revolutions"), names("3 rev + 1", usesOf("turn")))
    }

    @Test
    fun `an answer has the symbol of its unit, whatever this is the symbol of without the query`() {
        val spain = LocaleData("ES", ',', '.', DateOrder.DayFirst)
        assertEquals("499 c·s", texts("1 AU to c*s").first())
        assertEquals("36,000 C", texts("10 A * 1 h in C").first())
        assertEquals("0.000005 F", texts("5 uF in farads").first())
        assertEquals("36,000 C", texts("10 A * 1 h").single { it.endsWith(" C") })
        // The symbols that say which version they are can be typed in every language.
        val answer = Engine(listOf("es")).answer(request("1 US gal en L", Options(1), spain)) as Response.Answered
        assertEquals("3,79 l", answer.answers.first().text)
    }

    @Test
    fun `a target with several meanings names them only if two answers have the same unit`() {
        val labels = { query: String -> answered(query).answers.map { it.label } }

        assertEquals("118.29 mL", labels("4 oz in ml").first())
        assertTrue(labels("1 GB in mb").none { "(" in it }, "${labels("1 GB in mb")}")
        assertTrue(labels("5 L in gallons").none { "(" in it }, "${labels("5 L in gallons")}")
        assertEquals(listOf("US gal", "imp gal"), answered("5 L in gal").answers.map { it.unit })
    }

    @Test
    fun `the unit of an answer says which version it is, and this is the one that the word means to the user`() {
        fun units(query: String, region: String, options: Options = Options(5)): List<String> {
            val locale = LocaleData(region, '.', ',', DateOrder.DayFirst)
            return (answer(query, options, locale) as Response.Answered).answers.map { it.unit }
        }
        assertEquals(listOf("L", "US qt", "cups", "US fl oz", "tbsp"), units("1 gal", "GB"))
        assertEquals("US gal", units("5 L", "US").first())
        assertEquals("imp gal", units("5 L", "GB").first())
        assertEquals("US gal/min", units("35 L / 50 s in gpm", "GB").first())
        assertEquals(units("atan(1)", "US"), units("atan(1)", "US", Options(5, favourites = mapOf("celsius" to 9.0))))
    }

    @Test
    fun `every unit of angles can become the usual one of a user`() {
        UnitData.angles.all.forEach { unit ->
            val word = answered("sin(30)", Options(5, favourites = mapOf(unit.id to 3.0))).alternatives.single()
            assertEquals(unit, (word.selected as UnitReading).factors.single().unit)
        }
        assertEquals("3 turns + 1 turn", answered("3 turns + 1").parsed.text)
    }

    @Test
    fun `the unit that an angle leaves open is none that has the same number as the target`() {
        val turns = Options(5, favourites = mapOf("turn" to 3.0))
        assertEquals("100 radians → turns", answered("100 to turns", turns).parsed.text)
        assertEquals("100 radians → revolutions", answered("100 to revolutions", turns).parsed.text)
        val word = answered("100 to revolutions", turns).alternatives.single()
        val turn = word.options.single { it.name == "turns" }
        val picked = Options(5, choices = listOf(ReadingChoice(word.span, turn.reading)))
        assertEquals("100 rev", answered("100 to revolutions", picked).answers.first().text)
    }

    @Test
    fun `an ambiguous word in a target of several units keeps its power`() {
        val line = answered("1.25 m2 in m2 + mm2").parsed.text
        assertEquals("1.25 meters^2 → meters^2 + mm^2", line)
        assertEquals(line, answered(line).parsed.text)
    }

    @Test
    fun `a compound unit can be a local one like any other`() {
        val local = Options(5, local = setOf("mile/hour"))
        assertEquals(answered("5 USD/kg").answers.map { it.text }, answered("5 USD/kg", local).answers.map { it.text })
        assertEquals("mile/hour", answered("60 km/h", local).answers.first().key)
    }

    @Test
    fun `a difference of two moments stays in the unit in which the calendar counts it`() {
        assertEquals("0 days", texts("today - today").first())
        assertEquals("3 days", texts("Jan 4, 2027 - Jan 1, 2027").first())
        assertEquals("0 h", texts("(8 am to 4 pm) - (7 am to 3 pm)").first())
    }

    @Test
    fun `the whole line that is typed again has the same answer`() {
        val query = "8 oz / 2 cups"
        val ounces = answered(query).alternatives.first()
        val picked = answered(
            query,
            Options(5, choices = listOf(ReadingChoice(ounces.span, UnitReading(UnitData.unit("ounce"))))),
        )
        assertEquals("8 oz avdp ÷ 2 US cups", picked.parsed.text)
        assertEquals(picked.answers.first().text, answered(picked.parsed.text).answers.first().text)

        val money = Options(5, favourites = mapOf("GBP" to 1.0))
        val price = answered("\$100 / 5 lb", money)
        assertEquals("100 USD ÷ 5 lb", price.parsed.text)
        assertEquals(price.answers.first().text, answered(price.parsed.text, money).answers.first().text)
    }

    @Test
    fun `a query from the history keeps the unit of each open angle`() {
        fun again(text: String, before: Options, after: Options): List<String> {
            val first = answered(text, before)
            val seen = first.alternatives.map { ReadingChoice(it.span, it.selected) }
            val second = answered(text, Options(5, favourites = after.favourites, readings = seen))
            assertEquals(first.parsed.text, second.parsed.text)
            return listOf(first, second).map { it.answers.first().text }
        }
        val none = Options(5)
        val degrees = Options(5, favourites = usesOf("degree"))

        assertEquals(listOf("1.5", "1.5"), again("sin(pi/2) + cos(60)", degrees, degrees))
        assertEquals(listOf("1.5", "1.5"), again("sin(pi/2) + cos(60)", degrees, none))
        assertEquals(listOf("57.3°", "57.3°"), again("round(atan(1)) in degrees", none, degrees))
        assertEquals(listOf("45°", "45°"), again("round(atan(1)) in degrees", degrees, none))
        assertEquals(listOf("0 °/s", "0 °/s"), again("round(atan(1) / 2 s) in deg/s", none, degrees))
    }

    @Test
    fun `the line says in which unit an angle is rounded`() {
        assertEquals("round(atan(1) → radians)", answered("round(atan(1))").parsed.text)
        assertEquals("floor(2 × (atan(1) → radians)) → degrees", answered("floor(2 atan(1)) in deg").parsed.text)
        assertEquals("45°", texts("round(atan(1) in deg)").first())
        assertEquals("round((atan(1) → degrees) + 45 degrees)", answered("round(atan(1) + 45 deg)").parsed.text)
        assertEquals(listOf(Span(6, 10)), answered("round(atan(1))").alternatives.map { it.span })
        assertEquals(
            "round((atan(1) → radians) ÷ 2 seconds) → degrees/second",
            answered("round(atan(1) / 2 s) in deg/s").parsed.text,
        )
        assertEquals("round((atan(1) → radians)/second)", answered("round(atan(1)/s)").parsed.text)
        listOf(Options(5), Options(5, favourites = usesOf("degree"))).forEach { options ->
            assertEquals("45°", answered("round(atan(1)/pi * 180°)", options).answers.first().text)
        }
    }

    @Test
    fun `an angle of a function goes with parts of an angle and with percentages`() {
        val degrees = Options(5, favourites = usesOf("degree"))
        val sum = answered("atan(1) + 30 min + 1", degrees)

        assertEquals("atan(1) + 30 arcminutes + 1 arcminute", sum.parsed.text)
        assertEquals(sum.answers.first().text, answered(sum.parsed.text, degrees).answers.first().text)
        assertTrue(sum.answers.any { it.text == "45.52°" }) { "${sum.answers}" }
        assertEquals("1.392699082", texts("atan(1) * (0.5 in %) + 1").first())
    }

    @Test
    fun `only a picked unit of an open angle is one that the user uses`() {
        val response = answered("sin(30)")
        val word = response.alternatives.single()
        val degree = word.options.single {
            it.reading != word.selected &&
                (it.reading as UnitReading).factors.single().unit.id == "degree"
        }
        val picked = answered("sin(30)", Options(5, choices = listOf(ReadingChoice(word.span, degree.reading))))

        assertEquals(emptyList<String>(), response.units)
        assertEquals("sin(30 degrees)" to listOf("degree"), picked.parsed.text to picked.units)
        assertEquals(listOf("degree"), answered("25 to deg").units)
        assertEquals(listOf("degree"), answered("sin(30 deg)").units)
    }

    @Test
    fun `favourites decide between the readings that fit, and unknown ones are ignored`() {
        val nautical = Options(5, favourites = usesOf("no-such-unit", "nautical-mile", "nanometer"))
        val tiny = Options(5, favourites = usesOf("nanometer", "nautical-mile"))

        assertEquals("20 nanometers", answered("20 nm").parsed.text)
        assertEquals("20 nautical miles", answered("20 nm", nautical).parsed.text)
        assertEquals(listOf("nautical-mile"), answered("20 nm", nautical).units)
        assertEquals("20 nanometers", answered("20 nm", tiny).parsed.text)
    }

    @Test
    fun `the units of the query are stronger than favourites`() {
        val fluid = Options(5, favourites = usesOf("fluid-ounce"))

        assertEquals("8 US fluid ounces", answered("8 oz", fluid).parsed.text)
        assertEquals("5 USD/pound → dollars/100 grams", answered("5 USD/lb in dollars/100g", fluid).parsed.text)
        assertEquals("8 ounces → grams", answered("8 oz in g", fluid).parsed.text)
    }

    @Test
    fun `a unit without a numerator is a unit too`() {
        val used = answered("(20 EUR + 10 USD)/mo").units
        val options = Options(5, favourites = usesOf(*used.toTypedArray()))

        assertTrue("/month" in used, "$used")
        assertFalse(answered("5 km", options).convertsTo("/month"))
        assertFalse(answered("5 km", options).convertsTo("no-such-unit"))
        assertEquals("/month", answered("50 ${engine.wordFor("/month", request("", options))?.text}").units.single())
    }

    @Test
    fun `a ratio is no angle`() {
        val used = answered("1 year * 2 h/day in hours").units + "hour/day"
        val answers = answered("90 degrees", Options(5, favourites = usesOf(*used.toTypedArray()))).answers

        assertFalse(answers.any { "/" in it.unit }, "$answers")
    }

    @Test
    fun `an answer names the units of the query`() {
        assertEquals(listOf("kilometer", "mile"), answered("5 km + 3 mi + 1 km").units)
        assertEquals(listOf("USD/hour", "EUR/hour"), answered("\$20/h in EUR/h").units)
        assertEquals(emptyList<String>(), answered("2 + 2").units)
    }

    @Test
    fun `an amount without a target converts to the other units of its dimension`() {
        val amount = answered("50 CAD")

        assertTrue(amount.convertsTo("USD"))
        assertFalse(amount.convertsTo("CAD"), "already there")
        assertFalse(amount.convertsTo("mile"))
        assertTrue(answered("5 km + 3 mi").convertsTo("foot"))
        listOf("50 CAD in USD", "2 + 2", "now").forEach { assertFalse(answered(it).convertsTo("EUR"), it) }
    }

    @Test
    fun `a unit is typed by its short name unless that means another one`() {
        fun word(key: String, vararg favourites: String) =
            engine.wordFor(key, request("", Options(1, favourites = usesOf(*favourites))))?.text

        listOf(
            "CAD" to "CAD",
            "inch" to "in",
            "mile" to "mi",
            "kilometer" to "km",
            "pound" to "lb",
            "fahrenheit" to "°F",
            "mile/hour" to "mph",
            "meter^2" to "m²",
            "USD/hour" to "USD/h",
        ).forEach { (key, name) -> assertEquals(name, word(key)) }
        assertEquals("nm", word("nanometer"))
        assertEquals("nanometers", word("nanometer", "nautical-mile", "nanometer"))
        val volumes = Options(1, favourites = mapOf("fluid-ounce" to 5.0, "ounce" to 2.0))
        assertEquals("oz avdp", engine.wordFor("ounce", request("", volumes))?.text)
        assertEquals(null, word("no-such-unit"))
    }

    @Test
    fun `the word of a unit is a target after an amount of its kind`() {
        val amounts = listOf("5 ft" to "inch", "20 USD" to "CAD", "20 lb" to "ounce", "3 h" to "minute") +
            listOf("20 mph" to "kilometer/hour", "50 CAD/h" to "USD/hour", "20 °C" to "fahrenheit")
        amounts.forEach { (amount, key) ->
            val word = engine.targetsAmong(sequenceOf(key), request(amount, Options(1))).single()
            assertTrue(answered(amount).convertsTo(key), amount)
            assertEquals(listOf(key), answered("$amount ${word.text}").answers.map { it.key }, "$amount ${word.text}")
        }
    }

    @Test
    fun `a word with two roles is the unit if it ends the query and fits`() {
        listOf(
            "5 ft in" to "5 feet → inches",
            "2 m in" to "2 meters → inches",
            "5 ft 3 in in" to "5 feet + 3 inches → inches",
            "5 ft in cm" to "5 feet → centimeters",
        ).forEach { (query, line) -> assertEquals(line, answered(query).parsed.text) }
        listOf("5 kg in", "10 pounds in", "40 Nm in").forEach {
            assertEquals(Reason.Incomplete, (answer(it) as Response.NotUnderstood).error.reason, it)
        }
    }

    @Test
    fun `the main answer shows the smallest part that the user wrote`() {
        fun main(query: String) = answered(query).answers.first().text

        listOf(
            "20deg + 2m + 3s" to "20.0342°",
            "20deg + 2m + 3s in deg" to "20.0342°",
            "-(20deg + 2m + 3s)" to "−20.0342°",
            "5 km + 3 m in km" to "5.003 km",
            "1 h + 2 s" to "1.0006 h",
            "2 h 5 min 3 s" to "2.0842 h",
            "123 km + 456 m in mi" to "76.712 mi",
            "5 euros 50 cents in USD" to "6.88 USD",
            "5 h 20 min" to "5.33 h",
        ).forEach { (query, answer) -> assertEquals(answer, main(query), query) }
        assertEquals("60.03 min", answered("1 h + 2 s").answers[1].text)
    }

    @Test
    fun `complex and infinite numbers are written as people type them`() {
        fun texts(query: String) = answered(query).answers.map { it.text }

        assertEquals(listOf("11 − 2i", "11.18 ∠ −10.3°"), texts("(3 + 4i) * (1 - 2i)"))
        assertEquals(listOf("−i", "1 ∠ −90°"), texts("1/i"))
        assertEquals(listOf("(3 + 4i) Ω"), texts("(3 + 4i) ohm"))
        assertEquals(listOf("2i A"), texts("2i A"))
        assertEquals(listOf("−1"), texts("e^(i*pi)"))
        assertEquals(listOf("∞ km/h"), texts("5 km / 0 h"))
        assertEquals(listOf("−∞"), texts("ln(0)"))
        assertEquals(listOf("∞"), texts("tan(90 deg)"))
    }

    @Test
    fun `errors have a type and a place`() {
        val unknown = answer("5 kilometters") as Response.NotUnderstood
        val impossible = answer("2 + 0/0") as Response.NotComputable
        val withoutRate = answer("5 GBP") as Response.NotComputable

        assertEquals(Reason.UnknownWord, unknown.error.reason)
        assertEquals(Span(2, 13), unknown.error.span)
        assertEquals(EvaluationError(EvaluationError.Reason.Undefined, Span(4, 7)), impossible.error)
        assertEquals("2 + 0 ÷ 0", impossible.parsed.text)
        assertEquals(EvaluationError.Reason.MissingRate, withoutRate.error.reason)
    }

    @Test
    fun `rates matter whenever there is money`() {
        listOf("5 USD", "10 EUR / 2 USD", "20% off (5 USD + 1 EUR)", "(5 km + 2 km)/EUR").forEach {
            assertTrue(
                answered(it).usesRates,
                it,
            )
        }
        listOf("5 km", "2 + 2", "now", "sqrt(5)", "20%").forEach { assertFalse(answered(it).usesRates, it) }
    }

    @Test
    fun `every kind of answer has its own text`() {
        assertEquals(Kind.Quantity to "1 day", main("24 h in days"))
        assertEquals(Kind.Quantity to "90°", main("90 deg in degrees"))
        assertEquals(Kind.Quantity to "300¢", main("3 dollars in cents"))
        assertEquals(Kind.Number to "1,000", main("10^3"))
        assertEquals(Kind.Percent to "50%", main("1/2 in percent"))
        assertEquals(Kind.Digits to "1010", main("10 in binary"))
        assertEquals(Kind.Unix to "1798608960", main("now in unix"))
        assertEquals(Kind.LocalTime to "December 29, 2026, 9:36 pm Pacific", main("now"))
        assertEquals(Kind.FromNow to "in 1 day", main("tomorrow"))
        assertEquals("in 3 h", answered("now + 3 h").answers[2].text)
    }

    @Test
    fun `a query that is only a date answers how far it is, and this answer can be typed to get the date`() {
        fun answers(query: String) = answered(query).answers.map { it.text }

        assertEquals(
            listOf("in 7 days", "January 5, 2027", "January 5, 2027, 8:00 am UTC", "1799136000"),
            answers("jan 5"),
        )
        assertEquals(listOf("4 days ago", "December 25, 2026"), answers("dec 25, 2026").take(2))
        assertEquals(listOf("today", "December 29, 2026"), answers("dec 29").take(2))
        assertEquals("in 368 days", answers("january 1, 2028").first())
        // What the query writes is not repeated.
        assertEquals(listOf("January 5, 2027", "January 5, 2027, 8:00 am UTC", "1799136000"), answers("In 7 days"))
        assertEquals("December 29, 2026", answers("today").first())
        assertEquals("December 25, 2026", answers("4 days ago").first())
        assertEquals("December 29, 2026, 7:36 pm Pacific", answers("2 hours ago").first())
        assertEquals(1, answered("today", Options(1)).answers.size)
        // A calculation and a time of day are not only a date.
        assertEquals("January 5, 2027", answers("dec 29 + 7 days").first())
        assertEquals("January 5, 2027, 9:00 am Pacific", answers("jan 5 at 9 am").first())
        assertEquals(listOf("1799136000"), answers("jan 5 in unix"))
        listOf("jan 5", "next friday", "march 3, 1985", "january 1, 2030").forEach { query ->
            val (distance, date) = answers(query)
            assertEquals(date, answers(distance).first(), query)
        }
    }

    private fun main(text: String): Pair<Kind, String> = answered(text).answers.first().let { it.kind to it.text }

    private fun answered(text: String, options: Options = Options(5)) = answer(text, options) as Response.Answered

    private fun Response.main(): String = (this as Response.Answered).answers.first().text

    private fun Response.line(): String = (this as Response.Answered).parsed.text

    private fun texts(text: String, now: Instant = defaultNow): List<String> =
        (answer(text, now = now) as Response.Answered).answers.map { it.text }

    private fun answer(
        text: String,
        options: Options = Options(5),
        locale: LocaleData = enUs,
        now: Instant = defaultNow,
    ): Response = engine.answer(request(text, options, locale, now))

    private fun request(text: String, options: Options, locale: LocaleData = enUs, now: Instant = defaultNow) =
        Request(text, locale, now, ZoneId.of("America/Los_Angeles"), rates, options)
}
