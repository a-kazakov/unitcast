package net.akazakov.unitcast.corpus

/** One query with what is expected of it. */
internal class CorpusRow(fields: Map<String, String>) {
    val id: String = fields.getValue("id")
    val query: String = fields.getValue("query")

    /** The query as a formula, or `null` if an error is expected. */
    val parsed: String? = fields["parsed"].takeIf { fields["expect"] == "ok" }

    /** The expected error, or `null`. */
    val error: String? = fields["error"].takeIf { fields["expect"] == "error" }

    init {
        require((parsed == null) != (error == null)) { "$id expects neither a value nor an error" }
    }
}

internal fun readResource(name: String): String =
    checkNotNull(CorpusRow::class.java.getResource("/$name")) { "missing $name" }.readText()

internal fun readCorpus(): List<CorpusRow> =
    readResource("corpus.jsonl").lines().filter { it.isNotBlank() }.map { CorpusRow(flatJson(it)) }

/** The codes of all currencies with a rate, in upper case. */
internal fun readCurrencyCodes(): List<String> = codeWithRate.findAll(
    readResource("rates-usd.json").substringAfter("\"usd\""),
)
    .map { it.groupValues[1] }
    .filter { it != MATHEMATICAL_CONSTANT }
    .map { it.uppercase() }
    .toList()

/** A token with the code of a number that every query may use. */
private const val MATHEMATICAL_CONSTANT = "pi"
private val codeWithRate = Regex(""""([a-z]+)"\s*:\s*[-\d]""")

private val jsonField = Regex(""""((?:[^"\\]|\\.)*)"\s*:\s*"((?:[^"\\]|\\.)*)"""")
private val jsonEscape = Regex("""\\(?:u([0-9a-fA-F]{4})|(.))""")
private const val HEXADECIMAL = 16

/** Reads one line that holds an object with nothing but strings in it. */
private fun flatJson(line: String): Map<String, String> =
    jsonField.findAll(line).associate { unescape(it.groupValues[1]) to unescape(it.groupValues[2]) }

private fun unescape(text: String): String = jsonEscape.replace(text) { match ->
    val (code, char) = match.destructured
    when {
        code.isNotEmpty() -> code.toInt(HEXADECIMAL).toChar().toString()
        char == "n" -> "\n"
        char == "t" -> "\t"
        else -> char
    }
}
