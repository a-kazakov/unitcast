package net.akazakov.unitcast.parser.core.token

import java.text.Normalizer

private const val SIGN_VARIANTS = "\u2212\u2013\u2010\u2011\u00d7\u00b7\u22c5\u00f7\u2215\u2044\u2192"
private const val SIGNS = "----***///\u2192"

/** Writes letters and signs that have several encodings in a single way. */
internal fun normalized(text: String): String {
    val plain = Normalizer.normalize(text, Normalizer.Form.NFKC)
    return plain.map(::plainSign).joinToString("")
}

private fun plainSign(char: Char): Char = when (val index = SIGN_VARIANTS.indexOf(char)) {
    -1 -> char
    else -> SIGNS[index]
}

/** The form in which phrases of the catalog and of the language pack are looked up; its case is kept. */
internal fun phraseKey(phrase: String): String = normalized(phrase).trim().split(whitespace).joinToString(" ")

private val whitespace = Regex("""\s+""")
