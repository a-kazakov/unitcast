package net.akazakov.unitcast.language

import java.text.Normalizer

/**
 * The towns, countries and states of `world-places.txt`, which `tools/places/generate.mjs` writes. The file is read
 * when the first name is looked up, and is kept as one text, in which the sorted lines are found by bisection.
 */
internal object Places {
    private val text: String by lazy { LanguageFiles.read("world-places.txt") }

    /** The codes of the regions with a name. `US-ME` is a state of the country `US`. */
    private val regions: Map<String, List<String>> by lazy {
        LanguageFiles.read("world-regions.txt").lineSequence().filter { it.isNotEmpty() }
            .groupBy({ it.substringBefore(SEPARATOR) }, { it.substringAfter(SEPARATOR) })
    }

    /** Words such as "in" that are also the abbreviation of a state. */
    private val ordinaryWords: Set<String> by lazy { Language("en").roles.mapTo(HashSet()) { it.phrase } }

    /** One meaning of a name. The [shownName] means the same time zone. */
    class Meaning(
        val key: String,
        val shownName: String,
        val zone: String,
        private val region: String,
        /** Whether the name alone may mean this place, although it means another one first. */
        val isOffered: Boolean,
    ) {
        fun isIn(code: String): Boolean = region == code || region.startsWith("$code-")
    }

    /** The places that a [phrase] can mean, best first, or the one in the region that ends the phrase. */
    fun find(phrase: String): List<Meaning> {
        val key = keyOf(phrase)
        val places = meaningsOf(key).filterIndexed { index, place -> index == 0 || place.isOffered }.toList()
        return places.ifEmpty { listOfNotNull(findInRegion(key, phrase)) }
    }

    fun isBeginning(phrase: String): Boolean = keyOf(phrase).let { text.startsWith("$it ", lineOf("$it ")) }

    /** All meanings in the order of the file. */
    fun all(): Sequence<Meaning> = text.lineSequence().filter { SEPARATOR in it }.map(::meaningOf)

    private fun findInRegion(key: String, phrase: String): Meaning? =
        key.indices.reversed().filter { key[it] == ' ' }.firstNotNullOfOrNull { space ->
            val codes = regions[key.substring(space + 1)].orEmpty()
            val meanings = if (codes.isEmpty()) emptySequence() else meaningsOf(key.substring(0, space))
            meanings.firstOrNull { place -> codes.any(place::isIn) }?.takeIf {
                isRegion(phrase, key.length - space - 1)
            }
        }

    /** An ordinary word at the end is the abbreviation of a state only in capitals or after a comma. */
    private fun isRegion(phrase: String, length: Int): Boolean {
        val word = phrase.takeLast(length)
        return word.lowercase() !in ordinaryWords || word == word.uppercase() ||
            phrase.dropLast(length).trimEnd().endsWith(',')
    }

    private fun meaningsOf(key: String): Sequence<Meaning> =
        generateSequence(lineOf(key)) { text.indexOf('\n', it) + 1 }
            .takeWhile { text.startsWith("$key$SEPARATOR", it) }
            .map { meaningOf(text.substring(it, text.indexOf('\n', it))) }

    private fun meaningOf(line: String): Meaning {
        val parts = line.split(SEPARATOR)
        val (key, name, zone, region) = parts
        return Meaning(key, name, zone, region, isOffered = parts.last() == OFFERED)
    }

    /** Where the first line whose name isn't before the [key] starts. */
    private fun lineOf(key: String): Int {
        var from = 0
        var to = text.length
        while (from < to) {
            val start = text.lastIndexOf('\n', (from + to) / 2 - 1) + 1
            if (text.substring(start, text.indexOf(SEPARATOR, start)) < key) {
                from = text.indexOf('\n', start) + 1
            } else {
                to = start
            }
        }
        return from
    }

    private const val SEPARATOR = '|'
    private const val OFFERED = "+"
}

/**
 * Accents and characters that only join letters, but not the vowels of the scripts of South and Southeast Asia and the
 * voice marks of kana, which make another letter.
 */
private val marks = Regex("""(?![\u0900-\u1cff\u3099\u309a])[\p{M}\u200c\u200d]""")
private val apostrophes = Regex("""\.|['’‘ʻ`](?=[\p{L}-])""")

/** Only between words: at the end of a name, a hyphen is a minus and a comma separates arguments. */
private val spaces = Regex("""(?<=\p{L})(?:-|\s*,\s*|\s+)(?=[\p{L}\d])""")
private val plainWords = Regex("[A-Za-z0-9]+(?: [A-Za-z0-9]+)*")
private val saint = Regex("""\bsaint(e?)\b""")
private val letters =
    mapOf('ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th") +
        mapOf('ı' to "i", 'ə' to "a")

/**
 * The form in which `world-places.txt` has the [name]: without accents, dots, apostrophes and hyphens, and with
 * "st" for "saint". `generate.mjs` does the same.
 */
internal fun keyOf(name: String): String {
    // The rest is slow, and most words need none of it.
    if (plainWords.matches(name)) return name.lowercase().replace(saint, "st$1")
    val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(marks, "").lowercase()
    val latin = plain.map { letters[it] ?: it.toString() }.joinToString("")
    return latin.replace(apostrophes, "").replace(spaces, " ").trim().replace(saint, "st$1")
}
