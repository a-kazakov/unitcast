package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.Scored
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
    private val priorities: Priorities,
    private val choices: List<ReadingChoice>,
    private val precedence: Precedence,
    private val languages: WordLanguages = WordLanguages(tokens, lexicon, priorities),
) {
    private val units = HashMap<Pair<Int, Int>, List<Scored<UnitSpelling>>>()

    /**
     * Units whose name has these tokens. If [isNumbered], the name has to begin with a number: only a slash or a word
     * like it makes a number a part of a name.
     */
    fun unitsAt(start: Int, end: Int, isNumbered: Boolean = false): List<UnitSpelling> {
        val isNumber = tokens[start] is Token.Number
        return if (isNumber == isNumbered) scoredAt(start, end).map { it.value } else emptyList()
    }

    /**
     * Whether these tokens are more likely a number or another word of a language that knows no unit with this name.
     */
    fun isWord(start: Int, end: Int): Boolean {
        val best = partsAt(start, end).firstOrNull() ?: return false
        return languages.meaningsAt(start, end).none { it.language == best.language && it.units.isNotEmpty() }
    }

    /** How far this [reading] of these tokens is from what they usually mean. */
    fun distanceOf(start: Int, end: Int, reading: Reading): Distance {
        val scored = scoredAt(start, end)
        val score = scored.first { it.value.reading == reading }.score
        return Distance(ofUser = scored.first().score / score, ofEverybody = scored.maxOf { it.everybody } / score)
    }

    private fun scoredAt(start: Int, end: Int) = units.getOrPut(start to end) {
        val codes = languages.meaningsAt(start, end).map { it.language }
        lexicon.unitsOf(tokens.key(start, end), priorities, languages.weightsAt(start, end, codes))
    }

    /** The words and units that a phrase can be, the one that the user has picked first. */
    private fun partsAt(start: Int, end: Int): List<Meaning> {
        val picked = pickedAt(start, end)
        val parts = languages.partsAt(start, end)
        return if (picked is WordReading) parts.sortedBy { it.word != picked } else parts
    }

    /** What the user has picked for this phrase, if it can mean that. */
    private fun pickedAt(start: Int, end: Int): Reading? {
        val span = tokens.span(start, end)
        val reading = choices.find { it.span == span }?.reading
        return when (reading) {
            is WordReading -> reading.takeIf { languages.meaningsAt(start, end).any { it.word == reading } }
            is UnitReading -> reading.takeIf { languages.meaningsAt(start, end).any { reading in it.units } }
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
        val parts = partsAt(start, end)
        val indexes = parts.withIndex().filter { (_, part) -> part.uses.isNotEmpty() }
            .associate { (index, part) -> part.language to index }
        return when {
            picked is UnitReading -> known.filter { it.language == null }.map { RankedUse(it.use) }

            parts.distinctBy { it.language }.size < 2 -> known.map { RankedUse(it.use) }

            else -> known.sortedBy { indexes[it.language] ?: -1 }.mapNotNull { phrase ->
                val index = indexes[phrase.language] ?: 0
                val (earlier, later) = listOf(parts.take(index), parts.drop(index))
                    .map { part -> part.filter { it.language != phrase.language } }
                lexicon.relations.behind(phrase.use, earlier, earlier + later)
            }
        }
    }

    /** The letters at [start] that multiply the number before them. */
    fun suffixAt(start: Int): NumberSuffix? {
        val isLetters = start > 0 && tokens[start] is Token.Word && tokens[start - 1] is Token.Number
        val parts =
            if (isLetters && pickedAt(start, start + 1) !is UnitReading) partsAt(start, start + 1) else emptyList()
        val best = parts.find { it.suffix != null }
        val suffix = best?.suffix
        val earlier = parts.takeWhile { it !== best }.filter { it.language != best?.language }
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

/**
 * How many times likelier than a reading the best one of the same word is.
 *
 * @property ofUser the best one for this user.
 * @property ofEverybody the best one without habits: they make their own meaning likelier, but make no other one
 * stranger.
 */
internal class Distance(val ofUser: Double, val ofEverybody: Double)

/** A meaning of a phrase, which after digits may be less likely than a unit. */
internal class RankedUse(val use: WordUse, val isBehindUnit: Boolean = false) {
    /** A number stays possible there: the search knows that it is unlikely. */
    val givesWay: Boolean get() = isBehindUnit && use !is WordUse.Number
}
