package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.withAverages
import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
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
    public fun answer(request: Request): Response {
        val query = with(request) { Query(text, locale, now, zone, options.choices) }
        return when (val parsed = parser.parse(query)) {
            is ParseResult.Failure -> Response.NotUnderstood(parsed.error)
            is ParseResult.Success -> calculate(parsed, request)
        }
    }

    private fun calculate(parsed: ParseResult.Success, request: Request): Response {
        val now = request.now.truncatedTo(ChronoUnit.SECONDS)
        val here = EnglishLanguage.zones.nameOf(request.zone)
        val evaluator = Evaluator(request.rates, here)
        val line = printer.print(evaluator.withAverages(parsed.tree), request.locale)
        return when (val evaluation = evaluator.evaluate(parsed.tree)) {
            is Evaluation.Failure -> Response.NotComputable(evaluation.error, line, parsed.ambiguousWords)

            is Evaluation.Success -> {
                val wanted = with(request.options) { AnswerRequest(answers, favourites, now, here) }
                val answers = Converter(request.rates).answersTo(evaluation.result, wanted)
                val text = AnswerText(request.locale, printer, request.rates)
                Response.Answered(line, parsed.ambiguousWords, answers.map(text::show), parsed.tree.mentionsMoney())
            }
        }
    }
}
