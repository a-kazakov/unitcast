package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.UnitPlace

/** How answers tell the distance between now and another time. */
public class AnswerWords internal constructor(private val words: WordLines, private val rules: PluralRules) {
    /** The current day. */
    public val today: String = words.all("from-today").first { it.number == 0 }.phrases.first()

    /** The text of a [date] with the name of its day in the week, from 1 to 7 as in ISO 8601. */
    public fun named(date: String, weekday: Int): String = words.text("day")
        .replace("{weekday}", words.all("weekday").first { it.number == weekday }.phrases.first())
        .replace("{date}", date)

    /** The time that is a [number] of the [unit], one of years, days, hours, minutes and seconds, ahead. */
    public fun ahead(unit: String, number: String, place: UnitPlace): String = write("ahead", unit, number, place)

    /** The time that was a [number] of the [unit], one of the same, ago. */
    public fun passed(unit: String, number: String, place: UnitPlace): String = write("passed", unit, number, place)

    private fun write(key: String, unit: String, number: String, place: UnitPlace): String =
        NameForms(words.all(key).first { it.argument == unit }.text).at(place, rules).replace("{0}", number)
}
