package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.withAverages
import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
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
import java.time.temporal.ChronoUnit

/**
 * Answers a line of text. This is the only entry point that an interface needs.
 *
 * Creating an engine reads the unit data and builds indexes: create it once, off the main thread, and keep it. It is
 * immutable, so several threads can use it. It has no clock and does no input or output.
 */
public class Engine {
    private val parser = QueryParser(UnitData.catalog, EnglishLanguage, contextRules)
    private val printer = ParsedLinePrinter(EnglishLanguage)

    /** Nothing in the [request] is more exact than a second. */
    public fun answer(request: Request): Response = when (val parsed = parse(request.text, request, choices = true)) {
        is ParseResult.Failure -> Response.NotUnderstood(parsed.error)
        is ParseResult.Success -> calculate(parsed, request)
    }

    /**
     * How to type the unit [key] into a query with the locale and the favourites of [request], whose text does not
     * matter. `null` if there is no such unit, or if none of its names means it to this user.
     */
    public fun wordFor(key: String, request: Request): UnitWord? {
        val unit = unitOf(key) ?: return null
        val label = unitText(unit, isPlural = true)
        val text = listOf(label, unit.factors.first().unit.many).find { word ->
            // After a number it is the unit of the amount, and after an amount the target.
            val amount = treeOf("1 $word", request, choices = false) as? Quantity
            val target = (treeOf("1 $word $word", request, choices = false) as? Convert)?.target as? Target.Unit
            amount?.unit?.key() == key && target?.expression?.key() == key
        }
        return text?.let { UnitWord(key, label, it) }
    }

    /**
     * Those of the [words] that convert the query of the [request] if they are typed after it. There are none if the
     * query has a target. After some amounts a unit belongs to the last number: `5 kg * 2 lb` does not convert
     * `5 kg * 2`.
     */
    public fun targetsAmong(words: Sequence<UnitWord>, request: Request): Sequence<UnitWord> {
        val amount = treeOf(request.text, request)
        if (amount == null || amount is Convert) return emptySequence()
        return words.filter { word ->
            val converted = treeOf("${request.text.trimEnd()} ${word.text}", request) as? Convert
            val target = converted?.target as? Target.Unit
            target?.expression?.key() == word.key && converted.value.hasSameMeaningAs(amount)
        }
    }

    private fun treeOf(text: String, request: Request, choices: Boolean = true): Node? =
        (parse(text, request, choices) as? ParseResult.Success)?.tree

    private fun parse(text: String, request: Request, choices: Boolean): ParseResult {
        val options = request.options
        val picked = if (choices) options.choices else emptyList()
        val seen = if (choices) options.readings else emptyList()
        val preferred = seen + options.favourites.mapNotNull { unitOf(it)?.toReading() }
        return parser.parse(Query(text, request.locale, request.now, request.zone, picked, preferred))
    }

    private fun calculate(parsed: ParseResult.Success, request: Request): Response {
        val now = request.now.truncatedTo(ChronoUnit.SECONDS)
        val here = EnglishLanguage.zones.nameOf(request.zone)
        val evaluator = Evaluator(request.rates, here)
        val line = printer.print(evaluator.withAverages(parsed.tree), request.locale)
        return when (val evaluation = evaluator.evaluate(parsed.tree)) {
            is Evaluation.Failure -> Response.NotComputable(evaluation.error, line, parsed.ambiguousWords)

            is Evaluation.Success -> {
                val favourites = request.options.favourites.filter { unitOf(it) != null }
                val wanted = AnswerRequest(request.options.answers, favourites, now, here)
                val answers = Converter(request.rates).answersTo(evaluation.result, wanted)
                val text = AnswerText(request.locale, printer, request.rates)
                val units = parsed.tree.units()
                Response.Answered(
                    line,
                    parsed.ambiguousWords,
                    answers.map(text::show),
                    usesRates = units.any { it.hasMoney() },
                    units = units.map { it.key() }.distinct(),
                    open = openDimension(evaluation.result),
                )
            }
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

private fun UnitExpression.toReading() = UnitReading(factors.map { TemplateFactor(it.unit, it.exponent) })
