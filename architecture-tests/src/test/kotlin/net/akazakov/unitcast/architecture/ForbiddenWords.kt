package net.akazakov.unitcast.architecture

import net.akazakov.unitcast.parser.core.Vocabulary

/** The context-dependent words. The parser rules are about them. */
private val contextWords =
    setOf(
        "per", "at", "in", "of", "off", "on", "for", "by", "into", "than", "after", "before", "from", "to", "until",
        "a", "an", "percent",
    )

/**
 * Ordinary words of programming, mathematics and the calendar that also name a unit or a dimension, or, like
 * "may", something else in the data. They are allowed in identifiers and the prose of comments, but not in
 * string literals or in a quantity such as "3 blips" in a comment. When new data clashes with another ordinary
 * word, the build fails and the word is added here.
 */
private val ordinaryWords =
    setOf(
        "second", "minute", "hour", "day", "week", "month", "year", "time", "point", "bar", "degree", "length",
        "area", "volume", "power", "force", "speed", "weight", "data", "bit", "byte", "may",
        "all", "as", "atom", "chain", "colon", "dot", "min", "nano", "one", "piece", "span", "token", "try", "user",
        "val",
    )

private val identifier = Regex("""[\p{L}_]+""")
private val camelCaseWord = Regex("""\p{Lu}+(?!\p{Ll})|\p{Lu}?\p{Ll}+""")
private val token = Regex("""\p{L}[\p{L}\p{N}]*|[\p{Sc}\p{So}]""")

private const val WORD = """\p{L}[\p{L}\p{N}]*"""
private const val OPERATOR = """\s*[/*·×]\s*\(?\s*"""

/** A number, or one in parentheses such as `(2 + 3)`, and what separates it from its unit. */
private const val NUMBER = """(?:\d|\([\d\s.,+\-*/×·^()]+\))[\s-]*"""
private val wordInQuantity = Regex("""(?:$NUMBER(?:$OPERATOR)?|\bper\s+)($WORD)""", RegexOption.IGNORE_CASE)

/** `/second` in `10 blips/second`; a slash without a number, as in "day/month", is prose. */
private val denominators = Regex("""$NUMBER$WORD(?:\s+$WORD)?((?:$OPERATOR$WORD)+)""")
private val lineStart = Regex("""\n\s*\*?""")
private val letterAfterNumber = Regex("""\d\s*(\p{L})(?![\p{L}\p{N}])""")

/** A comment, or a string or character literal; whichever starts first hides the other. */
private val commentOrLiteral =
    Regex(
        """//[^\n]*|/\*[\s\S]*?\*/|["]{3}[\s\S]*?["]{3}|"(?:\\.|[^"\\\n])*"|'(?:\\[^']+|[^'\\])'""",
    )

/** Code inside a string literal: `$name` or `${expression}`, unlike `$5` or `\$`. */
private val template = Regex("""(?<!\\)\$(?:\{[^{}]*\}|`[^`]+`|[\p{L}_][\p{L}\p{N}_]*)""")

/** Words and what can stand between the units of a product or of a list. */
private val listOfUnits = Regex("""(?:[\s\d/*·×^,;|-]|\\")*(?:(?:$token)(?:[\s\d/*·×^,;|-]|\\")*)+""")

/** Finds the spellings of [vocabularies] in the files of the parser modules. */
internal class ForbiddenWords(vocabularies: List<Vocabulary>) {
    private val names = vocabularies.flatMap { it.names }.map { it.lowercase().normalized() }.toSet() - contextWords
    private val symbols = vocabularies.flatMap { it.symbols }.map { it.normalized() }.toSet() - contextWords
    private val namesInCode =
        names.filterNot { it.length == 1 || it in ordinaryWords || it.removeSuffix("s") in ordinaryWords }.toSet()
    private val longest = (names + symbols).maxOfOrNull { it.count { char -> char == ' ' } + 1 } ?: 1

    fun inFile(path: String, content: String): List<String> =
        if (path.endsWith(".kt") || path.endsWith(".kts")) inKotlin(content) else inText(content)

    /**
     * Names in identifiers and comments, and everything that [inText] finds in literals. Ordinary words are
     * found in literals and in the quantities of comments only.
     */
    fun inKotlin(source: String): List<String> {
        val inIdentifiers =
            identifier.findAll(source).map { it.value }.toList().flatMap { name ->
                phrases(camelCaseWord.findAll(name).map { it.value }.toList())
            }
        val inTexts =
            commentOrLiteral.findAll(source).map { it.value }.toList().flatMap { text ->
                if (text.startsWith("//") || text.startsWith("/*")) {
                    find(text, namesInCode, symbols - ordinaryWords) + quantitiesIn(text)
                } else {
                    inText(text.trim('"', '\'').replace(template, " "))
                }
            }
        return (inIdentifiers.filter { it.lowercase() in namesInCode } + inTexts).distinct()
    }

    /**
     * The literals of a program that consist of names and symbols, such as "USD" or "mile/hour". A comment may explain
     * with real units what the program does, and a sentence for a person may contain an ordinary word.
     */
    fun inLiterals(source: String): List<String> = commentOrLiteral.findAll(source).map { it.value }
        .filterNot { it.startsWith("/") }
        .map { it.trim('"', '\'').replace(template, " ") }
        .filter { text -> listOfUnits.matches(text) && token.findAll(text).all { isName(it.value) } }
        .distinct().toList()

    /** One letter says nothing by itself. */
    private fun isName(word: String) =
        (word in symbols || word.lowercase() in names) && !(word.length == 1 && word.single().isLetter())

    /** Names and symbols in [text], which is a request or a table rather than code. */
    fun inText(text: String): List<String> = find(text, names)

    private fun find(text: String, names: Set<String>, symbols: Set<String> = this.symbols): List<String> {
        val phrases = phrases(token.findAll(text).map { it.value }.toList())
        // One letter says nothing by itself, except after a number.
        val letters = letterAfterNumber.findAll(text).map { it.groupValues[1] }
        return (phrases.filterNot { it.length == 1 && it.single().isLetter() } + letters)
            .filter { it in symbols || it.lowercase() in names }
            .distinct()
    }

    private fun quantitiesIn(comment: String): List<String> {
        val text = comment.replace(lineStart, " ")
        return (wordInQuantity.findAll(text) + denominators.findAll(text))
            .flatMap { token.findAll(it.groupValues[1]) }
            .map { it.value }
            .filter { it.lowercase() in names }
            .toList()
    }

    /** Every sequence of neighbouring [words] that is short enough to be a spelling. */
    private fun phrases(words: List<String>): List<String> =
        (1..longest).flatMap { size -> words.windowed(size) { it.joinToString(" ") } }

    private fun String.normalized(): String = token.findAll(this).joinToString(" ") { it.value }
}
