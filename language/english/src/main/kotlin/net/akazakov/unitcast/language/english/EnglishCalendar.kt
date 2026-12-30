package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.PrintedWords

private const val SHORT_NAME = 3

private val months =
    listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October") +
        listOf("November", "December")

private val weekdays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

internal val englishCalendar: CalendarWords =
    CalendarWords(months = numbered(months) + ("sept" to 9), weekdays = numbered(weekdays))

/** Full and short names in lower case with their numbers from one. */
private fun numbered(names: List<String>): Map<String, Int> = names
    .flatMapIndexed { index, name -> listOf(name, name.take(SHORT_NAME)).map { it.lowercase() to index + 1 } }
    .toMap()

internal val printedWords: PrintedWords =
    PrintedWords(
        months = months,
        beforeNoon = "am",
        afterNoon = "pm",
        percent = "%",
        timestamp = "unix",
        numberBase = "base",
        ahead = "in %s",
        passed = "%s ago",
        today = "today",
    )
