package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.withAverages
import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.time.temporal.ChronoUnit

/** The text of a [request] with one meaning, and what it is worth. */
internal class UnderstoodQuery(
    private val parsed: ParseResult.Success,
    private val request: Request,
    private val printer: ParsedLinePrinter,
    /** The units of a query if this user types it, or `null` if it has no meaning. */
    private val unitsIn: (String) -> List<UnitExpression>?,
) {
    private val here = EnglishLanguage.zones.nameOf(request.zone)
    private val evaluator = Evaluator(request.rates, here)
    private val places = parsed.ambiguousWords.filter { it.selected is ZoneReading }

    val evaluation: Evaluation = evaluator.evaluate(parsed.tree)

    val line: ParsedLine get() = printer.print(evaluator.withAverages(parsed.tree), request.locale)

    /** The units that the user has written or picked, and not those that the line only assumes. */
    val units: List<UnitExpression> = run {
        val picked = request.options.choices.map { it.span }.toSet()
        parsed.tree.units().filter { unit -> unit.factors.none { it.isOpen && it.span !in picked } }
    }

    /** The places that the user has picked. One that a name only means first does not count as used. */
    val pickedPlaces: List<Reading>
        get() = places.filter { word ->
            request.options.choices.any { it.span == word.span && it.reading == word.selected }
        }.map { it.selected }.distinct()

    /** The other places that the names could mean, best first. */
    val otherPlaces: List<ReadingChoice>
        get() = places.flatMap { word -> (word.options - word.selected).map { ReadingChoice(word.span, it) } }

    /** The answers for this [result] of the [evaluation]. The first one says for which places it is. */
    fun answersTo(result: Result): List<ShownAnswer> {
        val options = request.options
        val favourites = options.favourites.filterKeys { unitOf(it) != null }
        val now = request.now.truncatedTo(ChronoUnit.SECONDS)
        val wanted = AnswerRequest(options.answers, favourites, units, now, here)
        val text = AnswerText(request.locale, printer, request.rates, unitsIn)
        val answers = Converter(request.rates).answersTo(result, wanted).map(text::show)
        val main = answers.first()
        val unnamed = places.mapNotNull { (it.selected as? ZoneReading)?.name }.distinct().filter { it !in main.text }
        return listOf(main.at(unnamed.joinToString("; "))) + answers.drop(1)
    }
}
