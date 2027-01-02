package net.akazakov.unitcast.data

import java.lang.Character.UnicodeScript
import kotlin.random.Random

/** As many as a phone shows above its keyboard. More would not help anyone, even on a tablet. */
internal const val MOST_EXAMPLES = 20

/**
 * A [query] that an empty field can be filled with. The [group] is its kind, and its place on the screen. If it
 * [is shared][isShared] by all languages, its file has the international symbols of the units.
 */
data class Example(val group: Int, val query: String, val isShared: Boolean = false)

/**
 * The groups that come first in the first round, for the smallest screens: a plain conversion, a sum of units, and a
 * compound unit as the target.
 */
private val first = listOf(1, 5, 8)
private val others = listOf(2, 3, 4, 6, 7)
private val money = setOf(2, 7)

/** An example in words shows more of what the app understands than one in symbols, and there are fewer of them. */
private const val CHANCES_OF_WORDS = 6

/** The currency of the country is the most useful one there, but one line should not come back at each launch. */
private const val CHANCES_OF_OWN_MONEY = 4

/**
 * All examples together are at most this wide, in tenths of a narrow letter. So they fit on a phone of 411 dp above its
 * keyboard, in rows that are not quite full.
 */
private const val WIDEST = 2_550

/** This number of examples may have any length. */
private const val FREE_PLACES = 2

/** In a language with long words everywhere, this ends the search for shorter examples. */
private const val MOST_EXCHANGES = 400

/** What comes between a query and its target in the lines that all languages share. */
private const val TARGET = " > "

/** The currency of the country of the user in these lines. */
private const val OWN_CURRENCY = "{currency}"

/**
 * A number with its sign, also right after a letter, as in `1h30`. So the digit of `m2` is one too: no
 * rule for all scripts tells it from an amount, and it does no harm if `m2` and `m3` alone make no difference.
 */
private val number = Regex("""(?:(?<!\S)-)?\p{Nd}+(?:[.,:]\p{Nd}+)*""")

private val decimalPoint = Regex("""(?<=\d)\.(?=\d)""")

/**
 * The examples of one language. The [shared] lines are for all languages, with symbols only, and the [worded] ones are
 * in the words of this one. `raw/shared_examples.txt` describes both files.
 *
 * The app needs few of the lines at startup, so a line is only read when it is drawn.
 */
internal class ExamplePool(shared: List<String>, worded: List<String>, private val decimalSeparator: Char) {
    private val symbols = shared.filter(::isExample).groupBy(::groupOf)
    private val words = worded.filter(::isExample).groupBy(::groupOf)

    /** How the language writes a target, as in `{a} in {b}`. */
    private val target = worded.single { it.startsWith(TARGET_KEY) }.removePrefix(TARGET_KEY)

    /** All examples for a user with this [currency]. */
    fun all(currency: String?): List<Example> =
        symbols.values.flatten().filter { it.isFor(currency) }.map { inSymbols(it, currency) } +
            words.values.flatten().map(::inWords)

    /**
     * One example of each group, the most important first, because a screen with less room shows the first ones. Then
     * come more rounds, each in an order of its own, so no group has the best chances for the last places. The
     * same [number] always gives the same ones. The [currency] is that of the country, if it has one. The
     * shared lines are [rewritten][rewrite] for the user.
     */
    suspend fun draw(number: Int, currency: String?, rewrite: suspend (List<Example>) -> List<Example>): List<Example> {
        val random = Random(number)
        val rounds = generateSequence(first + others.shuffled(random)) { it.shuffled(random) }
        val drawn = buildList {
            rounds.flatten().take(MOST_EXAMPLES).forEach { group ->
                add(generateSequence { one(group, currency, random) }.first { !it.isLikeOneOf(this) })
            }
        }
        return rewrite(drawn).shortened(currency, random, rewrite)
    }

    /**
     * With a shorter example of the same group at some places, so there is room for all of them. Without the
     * places that are free from this, nobody would ever see the longest examples. What counts is the text that the user
     * sees. It is seldom shorter than the line in the file, so only short lines are [rewritten][rewrite] for it.
     */
    private suspend fun List<Example>.shortened(
        currency: String?,
        random: Random,
        rewrite: suspend (List<Example>) -> List<Example>,
    ): List<Example> {
        val shown = toMutableList()
        val places = indices.shuffled(random).drop(FREE_PLACES)
        var width = sumOf { widthOf(it.query) }
        repeat(MOST_EXCHANGES) {
            if (width <= WIDEST) return shown
            val place = places.random(random)
            val line = one(shown[place].group, currency, random)
            if (widthOf(line.query) < widthOf(shown[place].query)) {
                val other = rewrite(listOf(line)).single()
                val change = widthOf(other.query) - widthOf(shown[place].query)
                if (change < 0 && !other.isLikeOneOf(shown - shown[place])) {
                    shown[place] = other
                    width += change
                }
            }
        }
        return shown
    }

    private fun one(group: Int, currency: String?, random: Random): Example {
        val lines = symbols[group].orEmpty().filter { it.isFor(currency) }
        val worded = words[group].orEmpty()
        val own = if (currency != null && group in money) lines.filter { it.isAbout(currency) } else emptyList()
        // Each line has its first chance in its own list, and the further ones after all of them.
        val ownChances = own.size * (CHANCES_OF_OWN_MONEY - 1)
        val chance = random.nextInt(lines.size + ownChances + worded.size * CHANCES_OF_WORDS)
        return when {
            chance < lines.size -> inSymbols(lines[chance], currency)
            chance < lines.size + ownChances -> inSymbols(own[(chance - lines.size) % own.size], currency)
            else -> inWords(worded[(chance - lines.size - ownChances) % worded.size])
        }
    }

    private fun inSymbols(line: String, currency: String?): Example {
        val parts = numbersIn(queryOf(line)).replace(OWN_CURRENCY, currency.orEmpty()).split(TARGET)
        val query = parts.singleOrNull() ?: target.replace("{a}", parts[0]).replace("{b}", parts[1])
        return Example(groupOf(line), query, isShared = true)
    }

    private fun inWords(line: String) = Example(groupOf(line), numbersIn(queryOf(line)))

    /** The user’s number format may differ from that of the [query]. */
    private fun numbersIn(query: String) = query.replace(decimalPoint, "$decimalSeparator")
}

private const val TARGET_KEY = "target: "

private fun isExample(line: String) = line.firstOrNull()?.isDigit() == true

private fun groupOf(line: String) = line[0].digitToInt()

private fun queryOf(line: String) = line.substringAfter(' ')

/** Whether it differs from one of the [others] only in its numbers and spaces, or not at all. */
private fun Example.isLikeOneOf(others: List<Example>): Boolean = others.any { it.words() == words() }

/** The query without numbers and spaces: `22/7` and `72 / 7` are alike. */
private fun Example.words() = query.replace(number, "").filterNot { it.isWhitespace() }

/** About how wide the [query] is on the screen, in tenths of a narrow letter. */
private fun widthOf(query: String): Int = query.sumOf { letter ->
    when {
        letter.category == CharCategory.NON_SPACING_MARK -> 0
        letter.category != CharCategory.COMBINING_SPACING_MARK && !letter.isLetter() -> NARROW
        else -> widths[UnicodeScript.of(letter.code)] ?: USUAL
    }
}

private const val NARROW = 10
private const val USUAL = 13
private const val BROAD = 17
private const val WIDE = 25

/** The poster font has the narrow ones. */
private val widths =
    listOf(UnicodeScript.LATIN, UnicodeScript.GREEK, UnicodeScript.CYRILLIC).associateWith { NARROW } +
        listOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.HANGUL)
            .associateWith { WIDE } +
        listOf(UnicodeScript.TAMIL, UnicodeScript.MALAYALAM, UnicodeScript.MYANMAR, UnicodeScript.SINHALA)
            .associateWith { BROAD }

/** Not if it converts the [currency] to itself, or if there is none. */
private fun String.isFor(currency: String?): Boolean = OWN_CURRENCY !in this || (currency != null && currency !in this)

private fun String.isAbout(currency: String): Boolean = OWN_CURRENCY in this || currency in this
