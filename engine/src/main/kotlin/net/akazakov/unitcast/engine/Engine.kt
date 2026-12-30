package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key

/**
 * Answers a line of text. This is the only entry point that an interface needs.
 *
 * Creating an engine reads the unit data and builds indexes: create it once, off the main thread, and keep it. It is
 * immutable, so several threads can use it. It has no clock and does no input or output.
 *
 * A query may use the words of all [languages], which are codes of [supportedLanguages]. If a word means something in
 * two of them, the earlier one goes first. Other codes are ignored, and without any the first supported language is
 * read. The parsed line and the answers are in the language [shown], or else in the first one. Other languages need
 * another engine.
 */
public class Engine(languages: List<String> = supportedLanguages().take(1), shown: String? = null) {
    private val language = knownLanguages(languages).let { active ->
        LanguageSet(active, shown = shown?.takeIf { it in supportedLanguages() } ?: active.first())
    }
    private val parser =
        QueryParser(UnitCatalog(language.spellings, UnitData.clock, UnitData.angles), language, contextRules)
    private val printer = ParsedLinePrinter(language)
    private val unitText = UnitText(language.units, language.zones)
    private val typedText = UnitText(language.typedUnits, language.zones)

    /** Nothing in the [request] is more exact than a second. */
    public fun answer(request: Request): Response = when (val parsed = parse(request.text, request)) {
        is ParseResult.Failure -> Response.NotUnderstood(parsed.error)
        is ParseResult.Success -> calculate(parsed, request)
    }

    /**
     * How to type the unit [key] after a number into a query with the locale and the favourites of [request], whose
     * text does not matter. `null` if there is no such unit, or if none of its names means it to this user.
     */
    public fun wordFor(key: String, request: Request): UnitWord? = wordFor(key) { word ->
        val amount = treeOf("1 $word", request, choices = false) as? Quantity
        amount?.unit?.key() == key
    }

    /**
     * How to type those of the units [keys] that convert the query of the [request] if they are typed after it. There
     * are none if the query has a target. After some amounts a unit belongs to the last number: `5 kg * 2 lb` does not
     * convert `5 kg * 2`.
     */
    public fun targetsAmong(keys: Sequence<String>, request: Request): Sequence<UnitWord> {
        val amount = treeOf(request.text, request)
        if (amount == null || amount is Convert) return emptySequence()
        return keys.mapNotNull { key ->
            wordFor(key) { word ->
                val converted = treeOf("${request.text.trimEnd()} $word", request) as? Convert
                val target = converted?.target as? Target.Unit
                target?.expression?.key() == key && converted.value.hasSameMeaningAs(amount)
            }
        }
    }

    /** The unit [key] by the shortest of its names in an active language that [isUnderstood]. */
    private fun wordFor(key: String, isUnderstood: (String) -> Boolean): UnitWord? =
        unitOf(key)?.let { listOf(typedText.symbol(it), typedText.name(it)) }?.find(isUnderstood)
            ?.let { UnitWord(key, it) }

    private fun treeOf(text: String, request: Request, choices: Boolean = true): Node? {
        val options = if (choices) request.options else Options(1, favourites = request.options.favourites)
        return (parse(text, request, options) as? ParseResult.Success)?.tree
    }

    private fun parse(text: String, request: Request, options: Options = request.options): ParseResult {
        val favourites = options.favourites.entries.sortedByDescending { it.value }
        val preferred = favourites.mapNotNull { (key) -> readingOf(key) }
        return parser.parse(
            Query(text, request.locale, request.now, request.zone, options.choices, preferred, options.readings),
        )
    }

    private fun understood(parsed: ParseResult.Success, request: Request) =
        UnderstoodQuery(parsed, request, printer, language, unitText) {
            treeOf(it, request, choices = false)?.units()
        }

    private fun calculate(parsed: ParseResult.Success, request: Request): Response {
        val query = understood(parsed, request)
        return when (val evaluation = query.evaluation) {
            is Evaluation.Failure -> Response.NotComputable(evaluation.error, query.line, choicesOf(parsed))

            is Evaluation.Success -> {
                val answers = query.answersTo(evaluation.result)
                val all = answers.take(1) + answersElsewhere(query, request) + answers.drop(1)
                Response.Answered(
                    query.line,
                    choicesOf(parsed),
                    all.take(request.options.answers),
                    usesRates = query.units.any { it.hasMoney() },
                    units = query.keys + query.pickedPlaces.mapNotNull(::placeKeyOf),
                    open = openDimension(evaluation.result),
                )
            }
        }
    }

    private fun choicesOf(parsed: ParseResult.Success): List<WordChoice> = parsed.ambiguousWords.map { word ->
        WordChoice(word.span, word.selected, word.options.map { NamedReading(it, unitText.name(it)) })
    }

    /** The main answer for each other place that a name in the query could mean. */
    private fun answersElsewhere(query: UnderstoodQuery, request: Request): List<ShownAnswer> {
        val options = request.options
        return query.otherPlaces.take(options.answers - 1).mapNotNull { place ->
            val choices = options.choices.filter { it.span != place.span } + place
            val picked = Options(answers = 1, choices, options.favourites, options.readings)
            val parsed = parse(request.text, request, picked) as? ParseResult.Success
            val other = parsed?.let { understood(it, request) }
            val result = (other?.evaluation as? Evaluation.Success)?.result
            result?.let { other.answersTo(it).first().usedAs(listOfNotNull(placeKeyOf(place.reading))) }
        }
    }
}

/** The dimension of an amount that the query does not convert, or `null`. */
private fun openDimension(result: Result): Dimension? =
    (result as? Amount)?.takeIf { it.target == null && !it.dimension.isNone }?.dimension

/** Units come from the storage of an interface, which may be older than the data: `null` if there is none. */
internal fun unitOf(key: String): UnitExpression? = try {
    UnitData.expression(key).takeIf { it.factors.isNotEmpty() }
} catch (_: NoSuchElementException) {
    null
}

/** No unit has this sign in its key. */
private const val PLACE_SIGN = '@'

private fun placeKeyOf(reading: Reading): String? = (reading as? ZoneReading)?.let { PLACE_SIGN + it.name }

private fun readingOf(key: String): Reading? =
    if (key.startsWith(PLACE_SIGN)) ZoneReading(key.drop(1)) else unitOf(key)?.toReading()

private fun UnitExpression.toReading() = UnitReading(factors.map { TemplateFactor(it.unit, it.exponent) })
