package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

class EnglishLanguageTest {
    private val english = LanguageSet(listOf("en"), shown = "en")
    private val words = english.languages.single()

    @Test
    fun `every function and constant has a name`() {
        assertEquals(MathFunction.entries.toSet(), english.functions.map { it.function }.toSet())
        assertEquals(Constant.entries.toSet(), english.constants.map { it.constant }.toSet())
    }

    @Test
    fun `no phrase is listed twice with the same meaning`() {
        val lists =
            listOf(
                words.roles.map { "${it.role.id}: ${it.phrase}" },
                words.operators.map { it.phrase },
                words.functions.map { it.phrase to it.isAfter },
                words.numberWords.map { it.text },
                words.numberSuffixes.map { it.text },
            )

        lists.forEach { assertEquals(it.distinct(), it) }
    }

    @Test
    fun `number words have their values`() {
        val values = words.numberWords.associate { it.text to it.value.toLong() }

        assertEquals((0L..19L).toList(), wordsOf(NumberWordKind.Unit).map { values[it] })
        assertEquals((20L..90L step 10).toList(), wordsOf(NumberWordKind.Ten).map { values[it] })
        assertEquals(listOf(13L, 40L, 1_000_000L), listOf("thirteen", "forty", "million").map { values[it] })
    }

    @Test
    fun `months and weekdays have full and short names`() {
        val calendar = words.calendar

        for (month in Month.entries) {
            val name = month.getDisplayName(TextStyle.FULL, Locale.US)
            assertEquals(month.value, calendar.months[name.lowercase()])
            assertEquals(month.value, calendar.months[name.lowercase().take(3)])
            assertEquals("$name 5, 2027", english.printed.date(LocalDate.of(2027, month, 5)))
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
        val printed = english.printed
        val phrases = words.roles.map { it.phrase }.toSet()

        assertEquals("8:30 am", printed.time("8:30", true))
        assertEquals("8:30 pm", printed.time("8:30", false))
        assertTrue(
            phrases.containsAll(
                with(printed) { listOf(percent, timestamp, numberBase) },
            ),
        )
    }

    @Test
    fun `only a thousand needs no unit before the number`() {
        assertEquals(listOf("k"), words.numberSuffixes.filter { it.standsAlone }.map { it.text })
    }

    private fun wordsOf(kind: NumberWordKind): List<String> =
        words.numberWords.filter { it.kind == kind }.map { it.text }
}
