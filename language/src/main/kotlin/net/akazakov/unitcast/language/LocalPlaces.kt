package net.akazakov.unitcast.language

/**
 * The names of places in one language, `places.txt`: each line has the English name and then those of the language.
 * English has no such file.
 */
internal class LocalPlaces(files: LanguageFiles, words: WordLines) {
    private val lines: List<List<String>> by lazy { files.lines("places.txt").map { it.split(SEPARATOR) } }
    private val others = words.map("place") { phrase, entry -> phrase to checkNotNull(entry.argument) }
    private val englishNames: Map<String, String> by lazy {
        val names = lines.asReversed().flatMap { names -> names.drop(1).map { it to names[0] } } + others
        // The spelling itself decides between names that differ only in accents.
        names.associate { (name, english) -> keyOf(name) to english } +
            names.associate { (name, english) -> name.lowercase() to english }
    }
    private val shownNames: Map<String, String> by lazy {
        others.asReversed().associate { (name, english) -> english to name } + lines.associate { it[0] to it[1] }
    }
    private val beginnings: Set<String> by lazy {
        englishNames.keys.flatMapTo(HashSet()) { key ->
            key.indices.filter { key[it] == ' ' }.map { key.substring(0, it) }
        }
    }

    /** Pairs of an ending in a sentence and the one that the name has there. */
    private val endings: List<Pair<String, String>> = words.all("place-ending").flatMap { it.phrases }
        .map { keyOf(it.substringBefore('>')) to keyOf(it.substringAfter('>')) }

    /** The English name of the place that a [phrase] in any grammatical form names, or `null`. */
    fun englishNameOf(phrase: String): String? {
        val key = keyOf(phrase)
        val last = key.substringAfterLast(' ')
        val name = englishNames[phrase.lowercase()] ?: englishNames[key]
        return name ?: beginningsOf(key.substringBeforeLast(' ', "")).firstNotNullOfOrNull { beginning ->
            usualFormsOf(last).firstNotNullOfOrNull { englishNames["$beginning $it".trim()] }
        } ?: phrase.takeIf { lines.isEmpty() && WorldZones.meaningsOf(it).isNotEmpty() }
    }

    fun isBeginning(phrase: String): Boolean = beginningsOf(keyOf(phrase)).isNotEmpty()

    /** The beginnings of names that the words of [key] can stand for. Each word can have an ending of its own. */
    private fun beginningsOf(key: String): List<String> = when {
        key.isEmpty() -> listOf("")

        key in beginnings -> listOf(key)

        else -> beginningsOf(key.substringBeforeLast(' ', "")).flatMap { beginning ->
            usualFormsOf(key.substringAfterLast(' ')).map { "$beginning $it".trim() }.filter { it in beginnings }
        }
    }

    private fun usualFormsOf(word: String): List<String> = listOf(word) +
        endings.filter { (written) -> word.endsWith(written) }
            .map { (written, usual) -> word.removeSuffix(written) + usual }

    /** The name of the place with the [english] name, or `null` if the language has no other. */
    fun nameOf(english: String): String? = shownNames[english]

    private companion object {
        const val SEPARATOR = '|'
    }
}
