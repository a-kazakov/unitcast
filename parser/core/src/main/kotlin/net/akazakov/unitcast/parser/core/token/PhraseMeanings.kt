package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.language.NumberSuffix

/** What gives way if a word between two values could also be a unit. */
internal enum class Precedence {
    /** Not those that give way to a unit of an earlier language. */
    UnitsFirst,
    EveryWord,
}

/** What each phrase of one query means in all languages together, after the [choices] of the user. */
internal class PhraseMeanings(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val region: String,
    private val priorities: Priorities,
    private val choices: List<ReadingChoice>,
    private val precedence: Precedence,
    private val languages: WordLanguages = WordLanguages(tokens, lexicon, region, priorities),
) {
    private val units = HashMap<Pair<Int, Int>, List<UnitSpelling>>()

    /**
     * Units whose name has these tokens. If [isNumbered], the name has to begin with a number: only a slash or a word
     * like it makes a number a part of a name.
     */
    fun unitsAt(start: Int, end: Int, isNumbered: Boolean = false): List<UnitSpelling> {
        val isNumber = tokens[start] is Token.Number
        return if (isNumber == isNumbered) units.getOrPut(start to end) { readUnits(start, end) } else emptyList()
    }

    private fun readUnits(start: Int, end: Int): List<UnitSpelling> {
        val meanings = meaningsAt(start, end)
        val spellings = lexicon.unitsOf(tokens.key(start, end), region, priorities.ranks, meanings.map { it.language })
        val other = meanings.indexOfFirst { it.suffix != null || lexicon.relations.hold(it) }.takeIf { it >= 0 }
        val later = meanings.drop((other ?: return spellings) + 1).map { it.language }
        return spellings.map { if (it.language in later) it.asLater() else it }
    }

    /** Whether the best language only knows this phrase as a word between two values. */
    fun isRelation(start: Int, end: Int): Boolean =
        meaningsAt(start, end).firstOrNull()?.let(lexicon.relations::hold) == true

    /** The meanings of a phrase, the one that the user has picked first. */
    private fun meaningsAt(start: Int, end: Int): List<Meaning> {
        val picked = pickedAt(start, end)
        val meanings = languages.meaningsAt(start, end)
        return if (picked is WordReading) meanings.sortedBy { it.word != picked } else meanings
    }

    /** What the user has picked for this phrase, if it can mean that. */
    private fun pickedAt(start: Int, end: Int): Reading? {
        val span = tokens.span(start, end)
        val reading = choices.find { it.span == span }?.reading
        return when (reading) {
            is WordReading -> reading.takeIf { languages.meaningsAt(start, end).any { it.word == reading } }

            is UnitReading -> reading.takeIf {
                val codes = languages.meaningsAt(start, end).map { it.language }
                lexicon.unitsOf(tokens.key(start, end), region, emptyMap(), codes).any { it.reading == reading }
            }

            else -> null
        }
    }

    /** Prefer a unit for a single capital letter unless it starts the query. */
    fun usesAt(start: Int, end: Int): List<RankedUse> {
        val key = tokens.key(start, end)
        val known = lexicon.usesOf(key).ifEmpty { return emptyList() }
        val isSymbol = start > 0 && key.length == 1 && key.first().isUpperCase()
        val isUnit = tokens.isAfterNumber(start) && (!tokens[start].spaceBefore || precedence == Precedence.UnitsFirst)
        return ranked(known, start, end).filterNot { ranked ->
            val use = ranked.use
            (isUnit && ranked.givesWay) || (isSymbol && use is WordUse.Role && use.exactKey == null)
        }
    }

    private fun ranked(known: List<KnownPhrase>, start: Int, end: Int): List<RankedUse> {
        val picked = pickedAt(start, end)
        val meanings = meaningsAt(start, end)
        val indexes = meanings.withIndex().associate { (index, meaning) -> meaning.language to index }
        return when {
            picked is UnitReading -> known.filter { it.language == null }.map { RankedUse(it.use) }

            meanings.size < 2 -> known.map { RankedUse(it.use) }

            else -> known.sortedBy { indexes[it.language] ?: -1 }.mapNotNull { phrase ->
                val index = indexes[phrase.language] ?: 0
                val others = meanings.filter { it.language != phrase.language }
                lexicon.relations.behind(phrase.use, meanings.take(index), others)
            }
        }
    }

    /** The letters at [start] that multiply the number before them. */
    fun suffixAt(start: Int): NumberSuffix? {
        val isLetters = start > 0 && tokens[start] is Token.Word && tokens[start - 1] is Token.Number
        val meanings =
            if (isLetters && pickedAt(start, start + 1) !is UnitReading) meaningsAt(start, start + 1) else emptyList()
        val earlier = meanings.takeWhile { it.suffix == null }
        val suffix = meanings.getOrNull(earlier.size)?.suffix
        return when {
            suffix == null -> null
            earlier.any { language -> language.uses.any { it is WordUse.Number } } -> null
            earlier.any { it.units.isNotEmpty() } -> NumberSuffix(suffix.text, suffix.factor, standsAlone = false)
            else -> suffix
        }
    }

    /**
     * The words that are not units in one language and mean something else in another, the most likely meaning first.
     */
    fun contested(): List<Pair<Span, List<Meaning>>> = (0..<tokens.size).flatMap { start ->
        tokens.ends(start).map { end -> tokens.span(start, end) to languages.meaningsAt(start, end) }
            .filter { (_, meanings) -> meanings.distinctBy { it.word }.size > 1 }
    }

    /** The languages of the words that leave no doubt, and of those that the user has decided about. */
    fun usedLanguages(): Set<String> = languages.used { start, end -> pickedAt(start, end) }
}

/** A meaning of a phrase, which after digits may be less likely than a unit. */
internal class RankedUse(val use: WordUse, val isBehindUnit: Boolean = false) {
    /** A number stays possible there: the search knows that it is unlikely. */
    val givesWay: Boolean get() = isBehindUnit && use !is WordUse.Number
}
