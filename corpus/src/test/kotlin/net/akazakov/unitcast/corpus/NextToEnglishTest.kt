package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.language.languageCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** English queries keep their main answer whatever other language is active after English. */
class NextToEnglishTest {
    private class Reader(vararg languages: String) {
        private val engine = Engine(languages.toList(), shown = "en")

        fun mainAnswer(query: String): String? {
            val request = Request(query, enUs, corpusNow, corpusZone, corpusRates, Options(answers = 1))
            return (engine.answer(request) as? Response.Answered)?.answers?.first()?.text
        }
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `an English query has the same answer next to another language`(code: String) {
        val both = Reader("en", code)
        val changed = answers.keys.filter { both.mainAnswer(it) != answers[it] }

        assertEquals(emptyList<String>(), changed)
    }

    private companion object {
        /** Queries that found a word of another language, and that the corpus lacks. */
        val others = listOf(
            "5 km to miles",
            "5 ft 3 in in cm",
            "6 ft 2 in to meters",
            "10 miles at 3 m/km",
            "1:30 in minutes",
            "100 km in 2 hours",
            "60 mph for 90 min in km",
            "$5 per 2 lb",
            "18 kWh per 100 km",
            "(1500 W - 900 W) * 4 h in kWh",
            "5 V * 2 A",
            "220v / 10a",
            "50 GB at 12.5 MB/s",
            "70 kg at 15 mg/kg",
            "20% of 80",
            "20% off $80",
            "9 am to 5 pm in h",
            "3 pm Los Angeles in Rio de Janeiro",
            "now in Georgia",
            "3 days from now",
            "1 / (2 pi)",
            "1w2d in hours",
            "1 w 2 d in hours",
            "60 per minute",
            "5 mil USD in dollars",
            "5 mil km",
            "1 w + 2 days in hours",
            "2 w - 1 day in days",
            "1 w hours",
            "2 w minus 1 day in days",
            "2 mas + 1 radian",
            "5 TR",
            "5 ph",
            "3 ngan in square wa",
        )

        /** All queries with an answer. */
        val answers: Map<String, String> = Reader("en").let { alone ->
            val queries = (readCorpus().map { it.query } + others).distinct()
            queries.mapNotNull { query -> alone.mainAnswer(query)?.let { Pair(query, it) } }.toMap()
        }

        @JvmStatic
        fun languages(): List<String> = languageCodes - "en"
    }
}
