package net.akazakov.unitcast.language

/** The names of places in one language, `places.txt`: each line has the English name and then those of the language. */
internal class LocalPlaces(files: LanguageFiles, words: WordLines) {
    private val lines: List<List<String>> by lazy { files.lines("places.txt").map { it.split(SEPARATOR) } }
    private val englishNames: Map<String, String> by lazy {
        val others = words.map("place") { phrase, entry -> keyOf(phrase) to checkNotNull(entry.argument) }
        (lines.asReversed().flatMap { names -> names.drop(1).map { keyOf(it) to names[0] } } + others).toMap()
    }
    private val shownNames: Map<String, String> by lazy { lines.associate { it[0] to it[1] } }
    private val beginnings: Set<String> by lazy {
        englishNames.keys.flatMapTo(HashSet()) { key ->
            key.indices.filter { key[it] == ' ' }.map { key.substring(0, it) }
        }
    }

    /** Pairs of an ending in a sentence and the one that the name has there. */
    private val endings: List<Pair<String, String>> = words.all("place-ending").flatMap { it.phrases }
        .map { it.substringBefore('>') to it.substringAfter('>') }

    /** The English name of the place that a [phrase] in any grammatical form names, or `null`. */
    fun englishNameOf(phrase: String): String? {
        val key = keyOf(phrase)
        return englishNames[key] ?: endings.filter { (written) -> key.endsWith(written) }
            .firstNotNullOfOrNull { (written, usual) -> englishNames[key.removeSuffix(written) + usual] }
    }

    fun isBeginning(phrase: String): Boolean = keyOf(phrase) in beginnings

    /** The name of the place with the [english] name, or `null` if the language has no other. */
    fun nameOf(english: String): String? = shownNames[english]

    private companion object {
        const val SEPARATOR = '|'
    }
}
