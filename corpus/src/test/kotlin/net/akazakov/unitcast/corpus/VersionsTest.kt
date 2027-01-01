package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.LocaleData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** Queries whose answers have a unit with several versions for the same quantity, and the plain one of them. */
private val versions = listOf(
    "100 kW" to "horsepower",
    "5 L" to "gallon",
    "50 mL" to "fluid-ounce",
    "700 L" to "gallon",
)

/** A horsepower in an answer is the one that somebody gets who types the word alone. */
class VersionsTest {
    @ParameterizedTest
    @MethodSource("languages")
    fun `an answer has the version of a unit that its plain word means to the user`(code: String) {
        val engine = Engine(listOf(code, "en").distinct())
        val words = LanguageSet(listOf(code, "en").distinct(), shown = code).plainNames
        val problems = listOf(localeOf(code).region, "US", "GB").distinct().flatMap { region ->
            val locale = with(localeOf(code)) { LocaleData(region, decimalSeparator, groupSeparator, dateOrder) }
            fun answered(text: String): Response.Answered? {
                val request = Request(text, locale, corpusNow, corpusZone, corpusRates, Options(24))
                return engine.answer(request) as? Response.Answered
            }
            versions.filter { (_, id) -> id in words }.mapNotNull { (query, id) ->
                val meant = answered("5 ${words[id]}")?.units?.singleOrNull()
                val keys = answered(query)?.answers.orEmpty().mapNotNull { it.key }
                val others = versionsOf(id) - setOf(meant)
                val isRight = meant in keys && keys.none { it in others }
                if (isRight) null else "$region: $query is $keys, but ${words[id]} is $meant"
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    private fun versionsOf(id: String): Set<String> = when (id) {
        "horsepower" -> setOf("horsepower", "metric-horsepower")
        "gallon" -> setOf("gallon", "imperial-gallon")
        else -> setOf(id)
    }

    private companion object {
        @JvmStatic
        fun languages(): List<String> = languageCodes
    }
}
