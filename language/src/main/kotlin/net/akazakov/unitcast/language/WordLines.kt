package net.akazakov.unitcast.language

/** The lines `key: phrases` and `key argument: phrases`, whose meaning the header of `common/words.txt` explains. */
internal class WordLines(lines: List<String>) {
    private val entries: Map<String, List<Entry>> = lines.map(::Entry).groupBy { it.key }

    val keys: Set<String> get() = entries.keys

    class Entry(line: String) {
        private val name = line.substringBefore(':')
        val key: String = name.substringBefore(' ')

        /** What stands after the key, or `null`. */
        val argument: String? = name.substringAfter(' ', "").ifEmpty { null }
        val text: String = line.substringAfter(':').trim()

        /** The phrases of the text, which are separated by commas. */
        val phrases: List<String> get() = splitList(text).filter { it != NOTHING }
        val number: Int? get() = argument?.toInt()
    }

    fun all(key: String): List<Entry> = entries[key].orEmpty()

    /** The text of the first line with this [key], which has to exist. */
    fun text(key: String): String = checkNotNull(textOrNull(key)) { "no line $key" }

    fun textOrNull(key: String): String? = entries[key]?.first()?.text

    /** The first phrase of each line with this [key], by the arguments. */
    fun firstPhrases(key: String): Map<String, String> =
        all(key).asReversed().associate { checkNotNull(it.argument) to it.phrases.first() }

    /** Every phrase of the lines with this [key]. */
    fun <T> map(key: String, build: (phrase: String, entry: Entry) -> T): List<T> =
        all(key).flatMap { entry -> entry.phrases.map { build(it, entry) } }

    /** Every phrase of all lines, in lower case. */
    fun phrases(): Set<String> = entries.values.flatten().flatMap { it.phrases }.mapTo(HashSet()) { it.lowercase() }

    companion object {
        /** Says that a language has no word for this. */
        const val NOTHING = "-"
    }
}
