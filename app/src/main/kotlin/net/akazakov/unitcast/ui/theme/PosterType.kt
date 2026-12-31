package net.akazakov.unitcast.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.R

/** Sofia Sans Extra Condensed: one file, whose weight can vary. */
@OptIn(ExperimentalTextApi::class)
private val PosterFont = FontFamily(
    listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map { weight ->
        Font(
            R.font.sofia_sans_extra_condensed,
            weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        )
    },
)

/**
 * Everything about queries and answers, and the titles of the pages, is in the poster font: the display, headline and
 * title styles below. The body and label styles, for running text, stay in the font of the system.
 */
internal val PosterTypography = with(Typography()) {
    copy(
        // The main answer. Its first and last line keep the blank edges of the font, so in its box a single line is at
        // most 82 sp. Two lines are close to each other.
        displayLargeEmphasized = displayLargeEmphasized.poster(98, 98, FontWeight.ExtraBold, spacing = (-0.01).em),
        // The query.
        headlineLarge = headlineLarge.poster(33, 40, FontWeight.Medium),
        // The other answers and the examples, and, emphasized, their numbers and the titles of the pages.
        headlineSmall = headlineSmall.poster(27, 32, FontWeight.SemiBold),
        headlineSmallEmphasized = headlineSmallEmphasized.poster(27, 32, FontWeight.Bold),
        // The query in a low window, the history, and the sentence about the app.
        titleLarge = titleLarge.poster(22, 28, FontWeight.Medium),
        // The parsed line and the menus of its words, and, emphasized, the titles within a page.
        titleMedium = titleMedium.poster(20, 28, FontWeight.Medium),
        titleMediumEmphasized = titleMediumEmphasized.poster(20, 28, FontWeight.Bold),
        // The buttons with units, and notes next to an answer.
        titleSmall = titleSmall.poster(19, 24, FontWeight.SemiBold),
    )
}

private fun TextStyle.poster(size: Int, lineHeight: Int, weight: FontWeight, spacing: TextUnit = 0.sp) = copy(
    fontFamily = PosterFont,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = spacing,
)

/**
 * The letters of the poster font: Latin with the accents of most languages, Greek and Cyrillic. Vietnamese has Latin
 * letters too, but most of its accents are missing. A test compares this with the font.
 */
private val posterLetters = listOf(
    'A'..'\u0107', '\u010a'..'\u0113', '\u0116'..'\u011b', '\u011e'..'\u0123', '\u0126'..'\u0127', '\u012a'..'\u012b',
    '\u012e'..'\u0133', '\u0136'..'\u013e', '\u0141'..'\u0148', '\u014a'..'\u014d', '\u0150'..'\u015b',
    '\u015e'..'\u0167', '\u016a'..'\u016b', '\u016e'..'\u017e', '\u0218'..'\u021b', '\u0386'..'\u03ce',
    '\u0400'..'\u045f', '\u0490'..'\u0491', '\u1e80'..'\u1e85', '\u1e9e'..'\u1e9e', '\u1ef2'..'\u1ef3',
)

internal fun isInPosterFont(letter: Char): Boolean = posterLetters.any { letter in it }

private fun Char.isPartOfWord(): Boolean = isLetter() || Character.getType(this) in marks

private val marks = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK).map { it.toInt() }

/** The fonts of the system are wider and higher than the poster font: next to it, they look right at a smaller size. */
internal val SystemWords = SpanStyle(fontFamily = FontFamily.Default, fontSize = 0.85.em)

/**
 * The words of this text, from start to end, that need the font of the system. No word is in two fonts, and neither are
 * two words in Latin letters: if the poster font lacks an accent of one of them, all words are in the other font.
 */
internal fun CharSequence.systemWords(): List<IntRange> {
    val words = buildList {
        var start = 0
        while (start < this@systemWords.length) {
            var end = start
            while (end < this@systemWords.length && this@systemWords[end].isPartOfWord()) end++
            if (end > start) add(start until end)
            start = end + 1
        }
    }
    val missing = words.filter { word -> word.any { !isInPosterFont(this[it]) } }
    val lacksAccents = missing.any { word -> word.any { !isInPosterFont(this[it]) && this[it].isLatin() } }
    return if (lacksAccents) words else missing
}

private fun Char.isLatin(): Boolean = Character.UnicodeScript.of(code) == Character.UnicodeScript.LATIN

/** This text for a style of the poster font. */
internal fun CharSequence.inPosterFont(): AnnotatedString {
    val words = systemWords()
    val text = this as? AnnotatedString ?: AnnotatedString(toString())
    if (words.isEmpty()) return text
    return with(AnnotatedString.Builder(text)) {
        words.forEach { addStyle(SystemWords, it.first, it.last + 1) }
        toAnnotatedString()
    }
}
