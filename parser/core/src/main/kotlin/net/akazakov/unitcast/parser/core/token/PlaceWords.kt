package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** The zones and places that the words of one query name. The smallest number in [preference] comes first. */
internal class PlaceWords(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val preference: Map<Reading, Int>,
    private val choices: List<ReadingChoice>,
) {
    private val known = HashMap<Pair<Int, Int>, List<NamedZone>>()

    /** Of several places with one name, the one that the user has picked for this word, or else the best one. */
    fun zoneOf(start: Int, end: Int): NamedZone? {
        val places = known.getOrPut(start to end) { lexicon.zonesOf(tokens.key(start, end)) }
        if (places.size < 2) return places.firstOrNull()
        val ranked = places.sortedBy { preference[ZoneReading(it.name)] ?: preference.size }
        val span = tokens.span(start, end)
        val picked = choices.find { it.span == span }?.reading
        val place = ranked.find { ZoneReading(it.name) == picked } ?: ranked.first()
        return place.copy(word = AmbiguousWord(span, ZoneReading(place.name), ranked.map { ZoneReading(it.name) }))
    }
}
