package net.akazakov.unitcast.data

import kotlin.random.Random

/** More do not help anybody, even on a tablet. */
internal const val MOST_EXAMPLES = 10

/** A [query] that an empty field can be filled with. The [group] is its kind, and its place on the screen. */
data class Example(val group: Int, val query: String)

/** The groups that always get a row: a plain conversion, a sum of units, and any compound unit as the target. */
private val first = listOf(1, 5, 8)
private val others = listOf(2, 3, 4, 6, 7)
private val money = setOf(2, 7)

/** An example in words shows more of what the app understands than one in symbols, and there are fewer of them. */
private const val CHANCES_OF_WORDS = 6

/** The currency of the country is the most useful one there, but one line must not return at every start. */
private const val CHANCES_OF_OWN_MONEY = 4

/** What stands between a query and its target in the lines that all languages share. */
private const val TARGET = " > "

/** The currency of the country of the user in these lines. */
private const val OWN_CURRENCY = "{currency}"

private val decimalPoint = Regex("""(?<=\d)\.(?=\d)""")

/**
 * The examples of one language. The [shared] lines are for all languages, with symbols only, and the [worded] ones are
 * in the words of this one. `raw/shared_examples.txt` describes both files.
 *
 * A start of the app needs few of the lines, so a line is only read when it is drawn.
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
     * One example of each group and a second one of some, the most important first: a screen with less room shows the
     * first ones. The same [number] always gives the same ones. The [currency] is the one of the country, if it
     * has one.
     */
    fun draw(number: Int, currency: String?): List<Example> {
        val random = Random(number)
        val rest = others.shuffled(random)
        val ones = (first + rest).map { one(it, currency, random) }
        val more = rest.take(MOST_EXAMPLES - ones.size).map { group ->
            generateSequence { one(group, currency, random) }.first { it !in ones }
        }
        return ones + more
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
        return Example(groupOf(line), parts.singleOrNull() ?: target.replace("{a}", parts[0]).replace("{b}", parts[1]))
    }

    private fun inWords(line: String) = Example(groupOf(line), numbersIn(queryOf(line)))

    /** The user may write numbers in another way than the language of the [query] does. */
    private fun numbersIn(query: String) = query.replace(decimalPoint, "$decimalSeparator")
}

private const val TARGET_KEY = "target: "

private fun isExample(line: String) = line.firstOrNull()?.isDigit() == true

private fun groupOf(line: String) = line[0].digitToInt()

private fun queryOf(line: String) = line.substringAfter(' ')

/** Not if it converts the [currency] to itself, or if there is none. */
private fun String.isFor(currency: String?): Boolean = OWN_CURRENCY !in this || (currency != null && currency !in this)

private fun String.isAbout(currency: String): Boolean = OWN_CURRENCY in this || currency in this
