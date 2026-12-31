package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** The zones and places that the words of one query name. */
internal class PlaceWords(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val priorities: Priorities,
    private val choices: List<ReadingChoice>,
    private val languages: WordLanguages,
) {
    private val known = HashMap<Pair<Int, Int>, List<NamedZone>>()

    /** Of several places with one name, the one that the user has picked for this word, or else the best one. */
    fun zoneOf(start: Int, end: Int): NamedZone? {
        val places = known.getOrPut(start to end) { placesAt(start, end) }
        if (places.size < 2) return places.firstOrNull()
        val ranked = Score.ranked(places) { priorities.usesOf(ZoneReading(it.name)) }
        val span = tokens.span(start, end)
        val picked = choices.find { it.span == span }?.reading
        val place = ranked.find { ZoneReading(it.name) == picked } ?: ranked.first()
        return place.copy(word = AmbiguousWord(span, ZoneReading(place.name), ranked.map { ZoneReading(it.name) }))
    }

    private fun placesAt(start: Int, end: Int): List<NamedZone> {
        val key = tokens.key(start, end)
        val places = lexicon.zonesOf(key)
        return if (places.size < 2) places else lexicon.zonesOf(key, languages.weightsAt(start, end).keys)
    }
}
