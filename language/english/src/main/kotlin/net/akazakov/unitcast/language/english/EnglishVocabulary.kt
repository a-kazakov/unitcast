package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.Vocabulary

/**
 * The names of things that this pack defines: months, days of the week and the curated places. Universal time is not a
 * place, and it has the same name in every language. The towns in the data file are not here, because many of them are
 * common words, such as "split" and "reading".
 *
 * The other words of the pack are not here. Rules are about words such as "per" and "next", and nobody can
 * write a comment about the parser without "one" and "and".
 */
internal object EnglishVocabulary : Vocabulary {
    private val places = curatedZones.filter { '/' in it.zone }

    override val names: Set<String> =
        englishCalendar.months.keys + englishCalendar.weekdays.keys + places.flatMap { it.names }

    override val symbols: Set<String> = emptySet()
}
