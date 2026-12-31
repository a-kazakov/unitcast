package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.WordRole

/** What a phrase of a query can stand for in one [language]. */
internal class Meaning(
    val language: String,
    key: String,
    val uses: List<WordUse>,
    /** What it multiplies the number before it by. */
    val suffix: NumberSuffix?,
    /** The most likely one first. */
    val units: List<UnitReading>,
) {
    private val ids: Set<String> =
        (uses.map { it.id } + listOfNotNull(suffix?.factor?.toPlainString())).toSortedSet()

    /** What it means besides units, unless this is nothing at all. */
    val word: WordReading? =
        if ((ids - silent.id).isEmpty()) null else WordReading(key + ids.joinToString("+", prefix = "="))

    /** All its readings, the most likely one first. */
    val readings: List<Reading> get() = listOfNotNull(word) + units

    /** What it more likely means. Languages that agree about this leave no doubt. */
    val usual: Pair<WordReading?, UnitReading?> get() = word to units.firstOrNull()

    val roles: Set<WordRole> get() = uses.mapNotNullTo(HashSet()) { (it as? WordUse.Role)?.role }
}

/** What decides between the meanings of a word besides the text. */
internal class Priorities(
    /** All languages, the best one first. */
    val languages: List<String>,
    val seen: List<ReadingChoice> = emptyList(),
    preferred: Map<Reading, Double> = emptyMap(),
) {
    /** The smallest number comes first. Readings with equal scores have the same one. */
    val ranks: Map<Reading, Int> = run {
        val earlier = seen.map { it.reading }.distinct()
        val scores = (preferred - earlier).values.distinct().sortedDescending()
        (preferred - earlier).mapValues { (_, score) -> earlier.size + scores.indexOf(score) } +
            earlier.withIndex().associate { (rank, reading) -> reading to rank }
    }
}

internal fun Priorities.isSameAs(other: Priorities): Boolean =
    seen.isEmpty() == other.seen.isEmpty() && ranks == other.ranks && languages == other.languages

/**
 * Finds out for each phrase of one query which languages know it, and which of them comes first: the one with the
 * reading that the text had earlier, then the one that knows most of the other words, then the one whose meaning the
 * user prefers, and then the one that the user prefers.
 *
 * Only the readings that are [usable] in this query count for the third step. Phrases that are not there have none that
 * the user prefers, or nobody knows yet what fits.
 */
internal class WordLanguages(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val region: String,
    private val priorities: Priorities,
    private val usable: Map<Span, Set<Reading>> = emptyMap(),
) {
    private val known = HashMap<Pair<Int, Int>, List<Meaning>>()
    private val ordered = HashMap<Pair<Int, Int>, List<Meaning>>()

    /** For each token the languages that know a phrase with it. */
    private val languagesByToken: List<Set<String>> by lazy {
        val languages = List(tokens.size) { HashSet<String>() }
        fun add(codesOf: (Int, Int) -> Collection<String>) {
            for (start in languages.indices) {
                for (end in tokens.ends(start)) {
                    val codes = codesOf(start, end)
                    languages.subList(start, end).forEach { it += codes }
                }
            }
        }
        add { start, end -> knownAt(start, end).map { it.language } }
        // Most queries name no place, and there are many place names.
        if (languages.withIndex().any { (index, codes) -> codes.isEmpty() && tokens[index] is Token.Word }) {
            add { start, end -> lexicon.languagesOfPlace(tokens.key(start, end)) }
        }
        languages
    }

    /** The meanings of a phrase in all languages that know it, the best language first. */
    fun meaningsAt(start: Int, end: Int): List<Meaning> = ordered.getOrPut(start to end) {
        val known = knownAt(start, end)
        if (known.size < 2) known else sorted(start, end, known)
    }

    /** All languages for the name of a place, those that know most of the other words first. */
    fun around(start: Int, end: Int): List<String> {
        val evidence = evidenceFor(start, end, priorities.languages.toSet())
        return priorities.languages.sortedBy { language -> -evidence.count { language in it } }
    }

    /**
     * The languages of the words that mean the same in all of them, and those in which a word has the reading that the
     * user has [picked].
     */
    fun used(picked: (start: Int, end: Int) -> Reading?): Set<String> {
        val used = HashSet<String>()
        var start = 0
        while (start < tokens.size) {
            val end = tokens.ends(start).firstOrNull { knownAt(start, it).isNotEmpty() } ?: (start + 1)
            val meanings = knownAt(start, end)
            val reading = picked(start, end)
            when {
                reading != null ->
                    meanings.filter { it.word == reading || it.units.firstOrNull() == reading }.mapTo(used) {
                        it.language
                    }

                meanings.distinctBy { it.usual }.size < 2 ->
                    used += languagesByToken.subList(start, end).reduce { all, others -> all.intersect(others) }
            }
            start = end
        }
        return used
    }

    private fun sorted(start: Int, end: Int, known: List<Meaning>): List<Meaning> {
        val span = tokens.span(start, end)
        val seen = priorities.seen.filter { it.span == span }.map { it.reading }
        val evidence = evidenceFor(start, end, known.map { it.language }.toSet())
        return known.sortedWith(
            compareBy(
                { meaning -> seen.none { it in meaning.readings } },
                { meaning -> -evidence.count { meaning.language in it } },
                { rankOf(it, start, end, usable[span].orEmpty()) },
                { priorities.languages.indexOf(it.language) },
            ),
        )
    }

    /**
     * For each other word that some of the [languages] know and others do not, those that know it. Digits and signs say
     * nothing: a language may only have a name for a whole that the others build from parts.
     */
    private fun evidenceFor(start: Int, end: Int, languages: Set<String>): List<Set<String>> =
        languagesByToken.filterIndexed { index, _ -> index !in start..<end && tokens[index] is Token.Word }
            .map { it.intersect(languages) }
            .filter { it.isNotEmpty() && it.size < languages.size }

    /** How much the user prefers what a word more likely means in this language, of the readings that [fit]. */
    private fun rankOf(meaning: Meaning, start: Int, end: Int, fit: Set<Reading>): Int {
        val ranks = priorities.ranks
        if (fit.isEmpty()) return ranks.size
        val units = lexicon.unitsOf(tokens.key(start, end), region, ranks, listOf(meaning.language)).map { it.reading }
        val reading = (listOfNotNull(meaning.word) + units).find { it in fit }
        return ranks[reading] ?: ranks.size
    }

    /** The meanings of the phrases that differ between languages, if the user prefers one of their readings. */
    fun disputed(): Map<Span, List<Meaning>> {
        val disputed = LinkedHashMap<Span, List<Meaning>>()
        if (priorities.ranks.isEmpty()) return disputed
        for (start in 0..<tokens.size) {
            for (end in tokens.ends(start)) {
                val meanings = meaningsAt(start, end)
                val isOpen = meanings.size > 1 && meanings.any { it.readings.any(priorities.ranks::containsKey) }
                if (isOpen) disputed[tokens.span(start, end)] = meanings
            }
        }
        return disputed
    }

    private fun knownAt(start: Int, end: Int): List<Meaning> = known.getOrPut(start to end) {
        val isAfterNumber = start > 0 && end == start + 1 && tokens[start - 1] is Token.Number
        lexicon.meaningsOf(tokens.key(start, end), region, isAfterNumber)
    }
}
