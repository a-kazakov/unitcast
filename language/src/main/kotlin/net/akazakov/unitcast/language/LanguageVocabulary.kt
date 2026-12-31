package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.Vocabulary
import net.akazakov.unitcast.units.UnitData

/**
 * The names of things: units, currencies, months, days of the week and the curated places, in English, in which the
 * parser is written. Universal time is not a place, and it has the same name in every language. The towns of the data
 * file are not here, because many of them are common words, such as "split" and "reading".
 *
 * The other words are not here. Rules are about words such as "per" and "next", and nobody can write a comment about
 * the parser without "one" and "and".
 */
internal object LanguageVocabulary : Vocabulary {
    private val english = LanguageSet(listOf("en"), shown = "en")
    private val calendar = english.languages.single().calendar
    private val length = UnitData.unit("meter").dimension
    private val places = curatedZones.filter { '/' in it.zone }

    override val names: Set<String> =
        english.spellings.filterNot { it.caseSensitive }.map { it.text }.toSet() +
            UnitData.definitionOf(UnitData.unit("meter")).prefixes.map { it.id } +
            calendar.months.keys + calendar.weekdays.keys + places.flatMap { it.names }

    /** People also write powers of a length without a sign, as in `m2`. */
    override val symbols: Set<String> =
        english.spellings.filter { it.caseSensitive }.flatMap { spelling ->
            val isLength = spelling.reading.factors.singleOrNull()?.unit?.dimension == length
            if (isLength) listOf(spelling.text, spelling.text + "2", spelling.text + "3") else listOf(spelling.text)
        }.toSet()
}
