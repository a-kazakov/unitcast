package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData

/**
 * Answers a line of text. This is the only entry point that an interface needs.
 *
 * Creating an engine reads the unit data and builds indexes: create it once, off the main thread, and keep it. It is
 * immutable, so several threads can use it. It has no clock and does no input or output.
 */
public class Engine {
    private val parser = QueryParser(UnitData.catalog, EnglishLanguage, contextRules)
    private val printer = ParsedLinePrinter(EnglishLanguage)

    public fun answer(request: Request): Response {
        val query = with(request) { Query(text, locale, now, zone, options.choices) }
        return when (val parsed = parser.parse(query)) {
            is ParseResult.Failure -> Response.NotUnderstood(parsed.error)
            is ParseResult.Success -> calculate(parsed, request)
        }
    }

    private fun calculate(parsed: ParseResult.Success, request: Request): Response {
        val line = printer.print(parsed.tree, request.locale)
        val here = EnglishLanguage.zones.nameOf(request.zone)
        return when (val evaluation = Evaluator(request.rates, here).evaluate(parsed.tree)) {
            is Evaluation.Failure -> Response.NotComputable(evaluation.error, line, parsed.ambiguousWords)

            is Evaluation.Success -> {
                val wanted = with(request.options) { AnswerRequest(answers, favourites, request.now, here) }
                val answers = Converter(request.rates).answersTo(evaluation.result, wanted)
                val text = AnswerText(request.locale, printer, request.rates)
                Response.Answered(line, parsed.ambiguousWords, answers.map(text::show), parsed.tree.mentionsMoney())
            }
        }
    }
}
