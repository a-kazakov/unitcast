package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

class EnglishLanguageTest {
    @Test
    fun `every function and constant has a name`() {
        assertEquals(MathFunction.entries.toSet(), EnglishLanguage.functions.map { it.function }.toSet())
        assertEquals(Constant.entries.toSet(), EnglishLanguage.constants.map { it.constant }.toSet())
    }

    @Test
    fun `no phrase is listed twice`() {
        val lists =
            listOf(
                EnglishLanguage.roles.map { it.phrase },
                EnglishLanguage.operators.map { it.phrase },
                EnglishLanguage.functions.map { it.phrase },
                EnglishLanguage.numberWords.map { it.text },
                EnglishLanguage.numberSuffixes.map { it.text },
            )

        lists.forEach { assertEquals(it.distinct(), it) }
    }

    @Test
    fun `number words have their values`() {
        val values = EnglishLanguage.numberWords.associate { it.text to it.value.toLong() }

        assertEquals((0L..19L).toList(), wordsOf(NumberWordKind.Unit).map { values[it] })
        assertEquals((20L..90L step 10).toList(), wordsOf(NumberWordKind.Ten).map { values[it] })
        assertEquals(listOf(13L, 40L, 1_000_000L), listOf("thirteen", "forty", "million").map { values[it] })
    }

    @Test
    fun `months and weekdays have full and short names`() {
        val calendar = EnglishLanguage.calendar

        for (month in Month.entries) {
            val name = month.getDisplayName(TextStyle.FULL, Locale.US)
            assertEquals(month.value, calendar.months[name.lowercase()])
            assertEquals(month.value, calendar.months[name.lowercase().take(3)])
            assertEquals(name, EnglishLanguage.printed.months[month.value - 1])
        }
        for (day in DayOfWeek.entries) {
            val name = day.getDisplayName(TextStyle.FULL, Locale.US).lowercase()
            assertEquals(day.value, calendar.weekdays[name])
            assertEquals(day.value, calendar.weekdays[name.take(3)])
        }
        assertEquals(9, calendar.months["sept"])
    }

    @Test
    fun `the words of the parsed line are words of the language`() {
        val printed = EnglishLanguage.printed
        val phrases = EnglishLanguage.roles.map { it.phrase }.toSet()

        assertTrue(
            phrases.containsAll(
                listOf(printed.beforeNoon, printed.afterNoon, printed.percent, printed.timestamp, printed.numberBase),
            ),
        )
    }

    @Test
    fun `only a thousand needs no unit before the number`() {
        assertEquals(listOf("k"), EnglishLanguage.numberSuffixes.filter { !it.needsUnitBefore }.map { it.text })
    }

    private fun wordsOf(kind: NumberWordKind): List<String> =
        EnglishLanguage.numberWords.filter { it.kind == kind }.map { it.text }
}
