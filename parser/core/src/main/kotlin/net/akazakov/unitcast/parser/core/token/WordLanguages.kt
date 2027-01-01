package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.Scored
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.NamedZone
import kotlin.math.pow

/** What a phrase of a query can stand for in one [language]. */
internal class Meaning(
    val language: String,
    private val key: String,
    val uses: List<WordUse>,
    /** What it multiplies the number before it by. */
    val suffix: NumberSuffix?,
    private val scoredUnits: List<Scored<UnitSpelling>>,
) {
    /** The most likely one first. */
    val units: List<UnitReading> = scoredUnits.map { it.value.reading }.distinct()

    private val ids: Set<String> =
        (uses.map { it.id } + listOfNotNull(suffix?.factor?.toPlainString())).toSortedSet()

    /** What it means besides units, unless this is nothing at all. */
    val word: WordReading? =
        if ((ids - silent.id).isEmpty()) null else WordReading(key + ids.joinToString("+", prefix = "="))

    /** All its readings, the most likely one first. */
    val readings: List<Reading> get() = listOfNotNull(word) + units

    val isNothing: Boolean get() = ids.isEmpty() && units.isEmpty()

    /** What it more likely means. Languages that agree about this leave no doubt. */
    val usual: Pair<WordReading?, UnitReading?> get() = word to units.firstOrNull()

    /** How likely it is: the word, or, if it is none, the best unit. */
    fun score(priorities: Priorities): Double =
        if (ids.isEmpty()) scoredUnits.first().score else Score.of(0, word?.let(priorities::usesOf) ?: 0.0)

    /**
     * The word and the units as separate meanings. Each of them has its own score, so a unit that does not
     * fit the query is no evidence about the word.
     */
    fun parts(): List<Meaning> = if (ids.isEmpty() || units.isEmpty()) {
        listOf(this)
    } else {
        listOf(
            Meaning(language, key, uses, suffix, emptyList()),
            Meaning(language, key, emptyList(), null, scoredUnits),
        )
    }

    val roles: Set<WordRole> get() = uses.mapNotNullTo(HashSet()) { (it as? WordUse.Role)?.role }
}

/** What the user has done and where the user is: everything besides the text that a [Score] depends on. */
internal class Priorities(
    /** All languages in the order of the user. */
    codes: List<String>,
    val region: String,
    /** How often the user has used each reading. */
    val habits: Map<Reading, Double> = emptyMap(),
    seen: List<ReadingChoice> = emptyList(),
    spoken: Map<String, Double> = emptyMap(),
    /** The default meaning in the country of the user. */
    val local: Set<Reading> = emptySet(),
) {
    private val uses: Map<Reading, Double> = habits + seen.associate { it.reading to Score.SEEN }

    /** The languages with their weights, 1 for the best one, which comes first. */
    val languages: Map<String, Double> = run {
        val scores = codes.withIndex().map { (index, code) -> code to Score.of(index, spoken[code] ?: 0.0) }
        val best = scores.maxOfOrNull { it.second } ?: 1.0
        scores.sortedByDescending { it.second }.associate { (code, score) -> code to score / best }
    }

    fun usesOf(reading: Reading): Double = uses[reading] ?: 0.0
}

/**
 * Finds out for each phrase of one query which languages know it, and how much each of them counts there: as much as
 * the user writes in it, and far more for each other word of the query that it knows and others do not.
 */
internal class WordLanguages(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val priorities: Priorities,
) {
    private val known = HashMap<Int, List<Meaning>>()
    private val ordered = HashMap<Int, List<Meaning>>()
    private val parts = HashMap<Int, List<Meaning>>()
    private val units = HashMap<Int, List<Scored<UnitSpelling>>>()
    private val places = HashMap<Int, List<NamedZone>>()
    private val starts = HashMap<Int, List<Int>>()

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

    /** How many words of the query each set of languages knows. */
    private val wordsByLanguages: Map<Set<String>, Int> by lazy {
        languagesByToken.filterIndexed { index, _ -> tokens[index] is Token.Word }.groupingBy { it }.eachCount()
    }

    /** The meanings of a phrase in all languages that know it, the best language first. */
    fun meaningsAt(start: Int, end: Int): List<Meaning> = ordered.getOrPut(placeOf(start, end)) {
        val known = knownAt(start, end)
        if (known.size < 2) known else sorted(start, end, known)
    }

    /** The words and the units of all languages that know a phrase, each by itself, the most likely one first. */
    fun partsAt(start: Int, end: Int): List<Meaning> =
        parts.getOrPut(placeOf(start, end)) { sorted(start, end, meaningsAt(start, end).flatMap { it.parts() }) }

    /** The units that a phrase names, the most likely one first. */
    fun unitsAt(start: Int, end: Int): List<Scored<UnitSpelling>> = units.getOrPut(placeOf(start, end)) {
        val codes = meaningsAt(start, end).map { it.language }
        lexicon.unitsOf(tokens.key(start, end), priorities, weightsAt(start, end, codes))
    }

    /** The zones and places that a phrase names, those of the best language first. */
    fun placesAt(start: Int, end: Int): List<NamedZone> = places.getOrPut(placeOf(start, end)) {
        val key = tokens.key(start, end)
        val places = lexicon.zonesOf(key)
        if (places.size < 2) places else lexicon.zonesOf(key, weightsAt(start, end).keys)
    }

    /** Where the phrases begin that end before the token [end] and have a meaning besides units in some language. */
    fun startsBefore(end: Int): List<Int> = starts.getOrPut(end) {
        (maxOf(end - MAX_PHRASE_TOKENS, 0)..<end).filter { lexicon.isPhrase(tokens.key(it, end)) }
    }

    /** How much each of the [languages] counts for a phrase, the best one first. */
    fun weightsAt(
        start: Int,
        end: Int,
        languages: Collection<String> = priorities.languages.keys,
    ): Map<String, Double> {
        val known = priorities.languages.filterKeys { it in languages }
        if (known.size < 2) return known
        val evidence = evidenceFor(start, end, known.keys)
        return known.map { (code, weight) -> code to weight * Score.SAID.pow(evidence[code] ?: 0) }
            .sortedByDescending { it.second }.toMap()
    }

    /**
     * The languages of the words that mean the same in all of them, and those in which a word has the reading that the
     * user has [picked]. A word that several languages know, and all of them, is no evidence of the language.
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
                    languagesByToken.subList(start, end).reduce { all, others -> all.intersect(others) }
                        .takeIf { it.size == 1 || it.size < priorities.languages.size }?.let(used::addAll)
            }
            start = end
        }
        return used
    }

    private fun sorted(start: Int, end: Int, known: List<Meaning>): List<Meaning> {
        val weights = weightsAt(start, end, known.mapTo(LinkedHashSet()) { it.language })
        return known.sortedByDescending { it.score(priorities) * weights.getValue(it.language) }
    }

    /**
     * How many other words each of the [languages] knows that not all of them know. Digits and symbols are no evidence:
     * a
     * language may only have a name for a whole that the others build from parts.
     */
    private fun evidenceFor(start: Int, end: Int, languages: Set<String>): Map<String, Int> {
        val own = (start..<end).filter { tokens[it] is Token.Word }.groupingBy { languagesByToken[it] }.eachCount()
        return wordsByLanguages.map { (codes, count) -> codes.intersect(languages) to count - (own[codes] ?: 0) }
            .filter { (codes, _) -> codes.size < languages.size }
            .flatMap { (codes, count) -> codes.map { it to count } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, counts) -> counts.sum() }
    }

    private fun knownAt(start: Int, end: Int): List<Meaning> = known.getOrPut(placeOf(start, end)) {
        val isAfterNumber = start > 0 && end == start + 1 && tokens[start - 1] is Token.Number
        lexicon.meaningsOf(tokens.key(start, end), priorities, isAfterNumber)
    }

    /** One number for the phrase from [start] to [end]. */
    private fun placeOf(start: Int, end: Int): Int = start * (tokens.size + 1) + end
}
