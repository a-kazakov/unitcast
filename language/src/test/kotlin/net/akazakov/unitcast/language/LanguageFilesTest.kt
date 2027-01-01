package net.akazakov.unitcast.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Every language has words for the same things, or says that it has none. */
class LanguageFilesTest {
    /** These lines are there as often as the language needs them. */
    private val optional = setOf("number", "myriad", "letters", "place", "moment", "from-today", "half-past") +
        setOf("month", "weekday", "this-weekday", "decimals-after", "tenths-left", "in-unit", "how-many-unit")

    /** Not every language has a clock that starts to count at another hour, or a phrase for two thirds. */
    private val rare = Regex("""^(oclock(-before)? |part 1\.5$)""")

    @Test
    fun `the words of all languages have the same keys`() {
        val english = keysOf("en")

        assertEquals(
            emptyMap<String, Any>(),
            languageCodes.associateWith { differences(english, keysOf(it)) }.withContent(),
        )
    }

    @Test
    fun `every language has all months, days and distances, a date and a time`() {
        val expected = (1..12).map { "month $it" } + (1..7).map { "weekday $it" } + (-1..1).map { "from-today $it" } +
            listOf("ahead", "passed").flatMap { key ->
                listOf("year", "day", "hour", "minute", "second").map { "$key $it" }
            } +
            listOf("date", "time", "locale")
        val missing = languageCodes.associateWith { code ->
            val names = (linesOf(code, "calendar.txt") + linesOf(code, "words.txt")).map { it.substringBefore(':') }
            expected - names.toSet()
        }

        assertEquals(emptyMap<String, Any>(), missing.withContent())
    }

    private fun keysOf(code: String): Set<String> = linesOf(code, "words.txt").map { it.substringBefore(':') }
        .filter { it.substringBefore(' ') !in optional && !rare.containsMatchIn(it) }.toSet()

    private fun linesOf(code: String, name: String): List<String> = LanguageFiles(code).lines(name)

    private fun differences(one: Set<String>, other: Set<String>): List<String> =
        (one - other).map { "$it is missing" } + (other - one).map { "$it is unknown" }

    private fun Map<String, List<String>>.withContent() = filterValues { it.isNotEmpty() }
}
