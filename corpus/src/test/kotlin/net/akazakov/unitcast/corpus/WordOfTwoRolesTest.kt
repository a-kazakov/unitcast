package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * In many languages one word both divides units and converts. Such a query means the same as with `/` and `→`, which
 * have one meaning each, and so does every other word for a quotient.
 */
class WordOfTwoRolesTest {
    /** A query in words, and the same with signs. */
    private data class Pair(val query: String, val signs: String)

    private class Reader(val code: String) {
        val words = LanguageSet(listOf(code), shown = code)
        private val engine = Engine(listOf(code), shown = code)
        private val expected = HashMap<String, String>()

        fun phrases(vararg roles: String): Set<String> =
            words.languages.single().roles.filter { it.role.id in roles }.mapTo(LinkedHashSet()) { it.phrase }

        val unitNames: Set<String> = words.spellings.mapTo(HashSet()) { it.text }

        /** The main answer. */
        fun answer(text: String): String {
            val request = Request(text, localeOf(code), corpusNow, corpusZone, corpusRates, Options(answers = 1))
            return (engine.answer(request) as? Response.Answered)?.answers?.first()?.text ?: "error"
        }

        fun differences(pairs: List<Pair>): List<String> = pairs.distinct()
            .map { Triple(it, answer(it.query), expected.getOrPut(it.signs) { answer(it.signs) }) }
            .filter { (_, actual, expected) -> actual != expected || expected == "error" }
            .map { (pair, actual, expected) -> "$code `${pair.query}` $actual, `${pair.signs}` $expected" }
    }

    /** The queries of one language in which the word [per] divides units and the word [into] converts. */
    private class Templates(private val reader: Reader, private val per: String, private val into: String) {
        private val hasTwoRoles = per == into

        /** A word that has both roles is tried with all the others. */
        private val tried = if (hasTwoRoles) Int.MAX_VALUE else 1
        private val overs = (reader.phrases("for", "over") - per - into).take(tried)
        private val lasting = (reader.phrases("for") - into).take(tried)

        /**
         * Not the word for an hour, as in `at the hour 3`, nor one for "and", as in `5 hours and 12 minutes`, and not
         * `во`, which is only a form of `в`.
         */
        private val ats =
            (reader.phrases("at") - reader.phrases("per", "and") - into - reader.unitNames - "во").take(tried)

        /** A word with one role is not ambiguous before any unit, so that two of the [rates] are enough. */
        fun all(): List<Pair> = if (hasTwoRoles) {
            rates.flatMap { (above, below) -> ofRates(above, below) } + ofShares(time) + ofInverses()
        } else {
            rates.take(2).flatMap { (above, below) -> ofRates(above, below) }
        }

        /** Rates of the units [above] for each of the units [below]. */
        private fun ofRates(above: List<String>, below: List<String>): List<Pair> = above.flatMap { a ->
            below.flatMap { b ->
                val rate = rate(a, b)
                // In Assamese "hour per kilometer" is the name of the speed.
                val inverses = above.flatMap { c -> below.map { it to c } }
                    .filterNot { (unit, one) -> "${alone(unit)} ${joined(per, each(one))}" in reader.unitNames }
                val conversions = targets(above, below) + inverses.map { (unit, one) -> converted(unit, one) }
                // An amount of time for so much an hour, in another currency, begins with the same words.
                val quotients = if (a in time) targets(above - a, below) + converted(a) else conversions
                val rates = listOf(rate) + conversions.map { rate + it } + productsOf(rate, above - a, below)
                rates + amountsFor(b, rate) + wages(a, b, above) +
                    (overs + lasting).flatMap { word ->
                        (quotients - converted(a)).filterNot { isSpeed(b, it) }.map { quotient(word, a, b) + it }
                    }
            }
        }

        /**
         * Whether an amount of the [unit] before this [conversion] is rather a speed: in Albanian "5 kilometers in
         * hours" is also "5 kilometers an hour".
         */
        private fun isSpeed(unit: String, conversion: Pair): Boolean = hasTwoRoles && unit in length &&
            time.any { each(it) == alone(it) && conversion.query.startsWith(joined(per, each(it))) }

        /** Units of which one is the inverse of the other. */
        private fun ofInverses(): List<Pair> = listOf("second", "millisecond").flatMap {
            listOf(convertedFrom(it, "hertz"), convertedFrom("hertz", it))
        }

        /** Hours of a day and the like. Without a target they are converted: eight hours are the third of a day. */
        private fun ofShares(units: List<String>): List<Pair> = units.flatMap { a ->
            (units - a).flatMap { b ->
                val rate = rate(a, b)
                val products = overs.map { rate + times(it, amount(5, b)) } + ats.map { times(it, amount(5, b), rate) }
                targets(units, units).map { rate + it } + products + products.flatMap { product ->
                    (units - a).map { product + converted(it) }
                } + ats.flatMap { at -> money.map { rate + times(at, "", rate(it, a)) } }
            }
        }

        private fun targets(above: List<String>, below: List<String>): List<Pair> =
            above.flatMap { c -> listOf(converted(c)) + (below - c).map { converted(c, it) } }

        private fun productsOf(rate: Pair, above: List<String>, below: List<String>): List<Pair> {
            val products = below.flatMap { m ->
                overs.map { rate + times(it, amount(5, m)) } + ats.map { times(it, amount(5, m), rate) }
            }
            return products + products.flatMap { product ->
                above.map { converted(it) }.filterNot { below.any { m -> isSpeed(m, it) } }.map { product + it }
            }
        }

        /** An amount for an amount of something else. Before its own unit again it is one of [amountsFor]. */
        private fun quotient(word: String, above: String, below: String) = Pair(
            "${amount(12, above)} ${joined(word, amount(5, below))}",
            "${amount(12, above)} / (${amount(5, below)})",
        )

        /**
         * An amount for a rate of the same [unit]. In another unit the query asks for a rate that is shown in it, as
         * `100 km for 5 h in meters` does.
         */
        private fun amountsFor(unit: String, rate: Pair): List<Pair> = lasting.map { times(it, amount(5, unit), rate) }

        /** An amount for a rate of money or for each unit of time, in another unit of what the rate is about. */
        private fun wages(unit: String, per: String, above: List<String>): List<Pair> =
            if (per in time || unit in money) {
                amountsFor(per, rate(unit, per)).flatMap { wage -> (above - unit).map { wage + converted(it) } }
            } else {
                emptyList()
            }

        private fun rate(above: String, below: String) = Pair(
            "${amount(12, above)} ${joined(per, each(below))}",
            "${amount(12, above)}/${each(below)}",
        )

        private fun converted(unit: String, below: String? = null) = Pair(
            joined(into, alone(unit)) + below?.let { " " + joined(per, each(it)) }.orEmpty(),
            "→ " + alone(unit) + below?.let { "/" + each(it) }.orEmpty(),
        )

        private fun convertedFrom(from: String, unit: String) = amount(12, from).let { amount ->
            Pair(amount, amount) + converted(unit)
        }

        private fun times(word: String, right: String) = Pair(joined(word, right), "* $right")

        private fun times(word: String, left: String, right: Pair) =
            Pair("$left ${joined(word, right.query)}".trim(), "$left * ${right.signs}".trim())

        private operator fun Pair.plus(next: Pair) = Pair("$query ${next.query}", "$signs ${next.signs}")

        private fun joined(word: String, next: String): String = when {
            word.endsWith("_") || word.endsWith("'") -> word.removeSuffix("_") + next
            else -> "$word $next"
        }

        private fun amount(number: Int, unit: String) =
            "$number ${nameOf(unit, UnitPlace.After(number.toBigDecimal()))}"

        private fun each(unit: String) = nameOf(unit, UnitPlace.Each)

        private fun alone(unit: String) = nameOf(unit, UnitPlace.Alone)

        private fun nameOf(unit: String, place: UnitPlace) = reader.words.units.nameOf(UnitData.unit(unit), place)
    }

    @Test
    fun `a chain of words for quotients and conversions means the same as with signs`() {
        val problems = languageCodes.parallelStream().map(::Reader).map { reader ->
            val converting = reader.phrases("in", "to")
            // "12 minutes for 5 kilometers in an hour" is about a speed where one word stands for both.
            val into = converting.firstOrNull { it !in reader.phrases("per") } ?: converting.first()
            val templates = reader.phrases("per").map { per ->
                Templates(reader, per, into = if (per in converting) per else into)
            }
            reader.differences(templates.flatMap(Templates::all))
        }.toList().flatten()
        assertEquals("", problems.joinToString("\n"))
    }

    /** Not every word for each one may stand behind an amount, and then the query is an error. */
    @Test
    fun `an amount for each one of so many is the total or an error, also if the word between them divides`() {
        val answers = languageCodes.parallelStream().map(::Reader).map { reader ->
            val words = reader.phrases("each").flatMap { each -> reader.phrases("for").map { each to it } }
            words.flatMap { (each, between) -> totals(reader, each, between) }.distinct()
                .map { (query, signs) -> Triple("${reader.code} `$query`", reader.answer(query), reader.answer(signs)) }
                .filter { (_, actual) -> actual != "error" }
        }.toList().flatten()
        val wrong = answers.filter { (_, actual, expected) -> actual != expected }
        assertEquals("", wrong.joinToString("\n"))
        assertTrue(answers.size > 200) { "only ${answers.size} queries have an answer" }
    }

    private fun totals(reader: Reader, each: String, between: String): List<Pair> {
        val units = reader.words.units
        val people = "5 ${units.nameOf(UnitData.unit("person"), UnitPlace.After(5.toBigDecimal()))}"
        val person = units.nameOf(UnitData.unit("person"), UnitPlace.Each)
        val month = units.nameOf(UnitData.unit("month"), UnitPlace.Each)
        return listOf("3 USD", "3 USD/$month").flatMap { price ->
            listOf("$price $each $between $people", "$people $between $price $each")
                .map { Pair(it, "$people * $price/$person") }
        }
    }

    /** A word that also means something else may make an error of the query, but never another answer. */
    @Test
    fun `a question for a percentage may have the sign or the word, and is a part or an error`() {
        val share = "120 / 150 → %"
        val answers = languageCodes.parallelStream().map(::Reader).map { reader ->
            shares(reader).distinct().map { Triple(reader.code, it, reader.answer(it)) }
                .also { all -> assertEquals(reader.answer(share), all.first { it.third != "error" }.third) }
                .filter { it.third != "error" }
                .map { (code, query, answer) -> "$code `$query`" to (answer == reader.answer(share)) }
        }.toList().flatten()
        assertEquals("", answers.filterNot { it.second }.joinToString("\n") { it.first })
        assertTrue(answers.size > 500) { "only ${answers.size} queries have an answer" }
    }

    private fun shares(reader: Reader): List<String> {
        val ofWhole = reader.phrases("share-of").map { "120 $it 150" }
        val afterWhole = reader.phrases("share-after").map { "150 $it 120".replace(" _", "") }
        // Some letters that convert are also a constant or a thousand after a number.
        val converting = reader.phrases("in", "to", "into").filter { reader.answer("120 ${it.trim('_')}") == "error" }
        val wholes = reader.phrases("of")
        val converted = reader.phrases("percent").flatMap { percent ->
            converting.take(1).flatMap { into -> wholes.take(1).map { "120 $into $percent $it 150" } }
        } + converting.flatMap { into -> wholes.take(1).map { "120 $into % $it 150" } } +
            wholes.flatMap { of -> converting.take(1).map { "120 $it % $of 150" } }
        return (ofWhole + afterWhole + converted + "120 → % / 1.5").map { it.replace("_ ", "") }
    }

    @Test
    fun `pi, which is also a foot in French, means the same as its sign`() {
        val formulas = listOf(
            "12 * π", "π * 12", "12 / π", "π / 12", "12 π", "2π", "(π)", "(π + 1) * 2", "2 * (π)", "12 / (π)", "2 ^ π",
            "π ^ 2", "2 ^ (π)", "2 π ^ 2", "-π", "π + π", "sin(π)", "sin(π / 2)", "cos(2 * π)", "sqrt(π)", "10 cm * π",
            "π * 10 cm", "10 cm / π", "10 cm / (π)", "10 cm * π / 2", "2 * π * 10 cm", "π * (10 cm) ^ 2", "10 m/s * π",
            "10 m/s / π", "100 USD / π", "5 kg / (2 * π)", "4 / 3 * π * (10 cm) ^ 3",
        )
        val problems = Reader("fr").differences(formulas.map { Pair(it.replace("π", "pi"), it) })
        assertEquals("", problems.joinToString("\n"))
    }

    private companion object {
        val time = listOf("hour", "minute", "day")
        val money = listOf("USD", "EUR")
        val length = listOf("kilometer", "meter")
        val mass = listOf("kilogram", "gram")
        val energy = listOf("kilocalorie", "kilojoule")

        val rates = listOf(
            length to time,
            money to time,
            time to length,
            energy to mass,
            money to mass,
            listOf("liter") to time,
            money to energy,
        )
    }
}
