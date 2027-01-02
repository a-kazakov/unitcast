package net.akazakov.unitcast.ui.theme

import android.icu.util.ULocale
import androidx.compose.material3.Typography
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.R
import java.lang.Character.UnicodeScript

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
 *
 * The [locales] choose between the forms that the font has for the same letter, see [posterLocales].
 */
internal fun posterTypography(locales: LocaleList, isDark: Boolean = false): Typography = with(Typography()) {
    fun TextStyle.poster(size: Int, lineHeight: Int, weight: FontWeight) = copy(
        fontFamily = PosterFont,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        letterSpacing = 0.sp,
        localeList = locales,
    )
    copy(
        // The main answer: a little larger than the others, and heavier.
        displaySmallEmphasized = displaySmallEmphasized.poster(36, 42, FontWeight.ExtraBold),
        // The query.
        headlineLarge = headlineLarge.poster(33, 40, FontWeight.Medium),
        // The other answers, and, emphasized, their numbers and the titles of the pages.
        headlineSmall = headlineSmall.poster(27, 32, FontWeight.SemiBold),
        headlineSmallEmphasized = headlineSmallEmphasized.poster(27, 32, FontWeight.Bold),
        // The title of the empty screen.
        headlineMediumEmphasized = headlineMediumEmphasized.poster(30, 34, FontWeight.Bold),
        // The query in a short window, and the history.
        titleLarge = titleLarge.poster(22, 28, FontWeight.Medium),
        // The parsed line, the menus of its words, and the line below the title of the empty screen. Emphasized: the
        // titles within a page.
        titleMedium = titleMedium.poster(20, 28, FontWeight.Medium),
        titleMediumEmphasized = titleMediumEmphasized.poster(20, 28, FontWeight.Bold),
        // The buttons with units, and notes next to an answer.
        titleSmall = titleSmall.poster(19, 24, FontWeight.SemiBold),
        // The examples, which are calmer in the light scheme.
        titleSmallEmphasized =
        titleSmallEmphasized.poster(19, 24, if (isDark) FontWeight.SemiBold else FontWeight.Medium),
    )
}

/** The Cyrillic letters of the font itself are for this language. */
private val bulgarian = Locale("bg")

/** The font has the usual ones under a single tag, that of the most likely language in this script. */
private val usual = Locale(mostLikely("und-Cyrl").language)

/**
 * The locales of a text in the poster font for somebody who uses these [languages], the most important one first, and
 * has these locales in the [system].
 *
 * The form of some letters depends on the language. In this font these are the Cyrillic ones. So the first of the
 * languages that is written in this script decides which letters all such texts have. The font has one set for
 * Bulgarian, and another one under a single tag, which every other language gets.
 * Each script of a text takes the first locale that is written in it, so this one comes before all others in Cyrillic,
 * and nothing else changes.
 */
internal fun posterLocales(languages: List<String>, system: List<Locale>): LocaleList {
    val deciding = languages.map(::Locale).find { it.isCyrillic() }
    val cyrillic = if (deciding == bulgarian) bulgarian else usual
    val place = system.indexOfFirst { it.isCyrillic() }.takeIf { it >= 0 } ?: system.size
    return LocaleList(system.take(place) + cyrillic + system.drop(place))
}

private fun Locale.isCyrillic(): Boolean = mostLikely(toLanguageTag()).script == "Cyrl"

/** The language [tag] with the language and the script that it most likely means, if it leaves them out. */
private fun mostLikely(tag: String): ULocale = ULocale.addLikelySubtags(ULocale.forLanguageTag(tag))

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

/** A mark belongs to the letter before it in every script. */
private fun Char.isMark(): Boolean = Character.getType(this) in marks

private val marks = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK).map { it.toInt() }

/** The fonts of the system are wider and higher than the poster font: next to it, they look right at a smaller size. */
internal val SystemWords = SpanStyle(fontFamily = FontFamily.Default, fontSize = 0.85.em)

/**
 * The words of this text, from start to end, that need the font of the system. A word ends where the script changes, as
 * in `5 lbをkgに`, so a unit looks the same next to every script. No word is in two fonts, and neither are two words
 * in Latin, Greek or Cyrillic: if the poster font lacks a letter of one, all words are in the other font.
 */
internal fun CharSequence.systemWords(): List<IntRange> {
    val words = buildList {
        var start = 0
        while (start < this@systemWords.length) {
            val end = endOfWord(start)
            if (end > start) add(start until end)
            start = maxOf(end, start + 1)
        }
    }
    val missing = words.filter { word -> word.any { !isInPosterFont(this[it]) } }
    val lacksLetters = missing.any { word -> word.any { !isInPosterFont(this[it]) && this[it].isOfPosterScript() } }
    return if (lacksLetters) words else missing
}

/**
 * The end of the word at [start], which is [start] itself if there is none. Scripts that the poster font does not have
 * may be mixed in a word, as Japanese does.
 */
private fun CharSequence.endOfWord(start: Int): Int {
    var end = start
    while (end < length && (this[end].isMark() || isLetterLike(start, end))) end++
    return end
}

private fun CharSequence.isLetterLike(one: Int, place: Int): Boolean =
    this[place].isLetter() && this[place].isOfPosterScript() == this[one].isOfPosterScript()

private val posterScripts = setOf(UnicodeScript.LATIN, UnicodeScript.GREEK, UnicodeScript.CYRILLIC)

private fun Char.isOfPosterScript(): Boolean = UnicodeScript.of(code) in posterScripts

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
