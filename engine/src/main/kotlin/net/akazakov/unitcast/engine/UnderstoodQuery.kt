package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.withAverages
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import java.time.temporal.ChronoUnit

/** The text of a [request] with one meaning, and what it is worth. */
internal class UnderstoodQuery(
    private val parsed: ParseResult.Success,
    private val request: Request,
    private val printer: ParsedLinePrinter,
    private val language: LanguageSet,
    private val unitText: UnitText,
    /** The units of a query if this user types it, or `null` if it has no meaning. */
    private val unitsIn: (String) -> List<UnitExpression>?,
) {
    private val here = language.zones.nameOf(request.zone)
    private val evaluator = Evaluator(request.rates, here)
    private val places = parsed.ambiguousWords.filter { it.selected is ZoneReading }

    val evaluation: Evaluation = evaluator.evaluate(parsed.tree)

    val line: ParsedLine get() = printer.print(evaluator.withAverages(parsed.tree), request.locale)

    /** The units that the user has written or picked, and not those that the line only assumes. */
    val units: List<UnitExpression> = run {
        val picked = request.options.choices.map { it.span }.toSet()
        parsed.tree.units().filter { unit -> unit.factors.none { it.isOpen && it.span !in picked } }
    }

    /** The keys of the [units], and of the set of units that the query asks for. */
    val keys: List<String>
        get() {
            val target = (parsed.tree as? Convert)?.target as? Target.Units
            return (units.map { it.key() } + target?.let { keysOf(it.expressions) }.orEmpty()).distinct()
        }

    /** The places that the user has picked. One that a name only means first does not count as used. */
    val pickedPlaces: List<Reading>
        get() = places.filter { word ->
            request.options.choices.any { it.span == word.span && it.reading == word.selected }
        }.map { it.selected }.distinct()

    /** The other places that the names could mean, best first. */
    val otherPlaces: List<ReadingChoice>
        get() = places.flatMap { word -> (word.options - word.selected).map { ReadingChoice(word.span, it) } }

    /** Whether the query is this distance from now, so that the [answer] would only repeat it. */
    private fun isQuery(answer: ShownAnswer): Boolean =
        answer.kind == ShownAnswer.Kind.FromNow && answer.text.equals(request.text.trim(), ignoreCase = true)

    /** The answers for this [result] of the [evaluation]. The first one says for which places it is. */
    fun answersTo(result: Result): List<ShownAnswer> {
        val options = request.options
        val sets = UnitData.sets.map { it.key }
        val favourites = options.favourites.filterKeys { it in sets || unitOf(it) != null }
        val now = request.now.truncatedTo(ChronoUnit.SECONDS)
        // One more, because one of them may be left out.
        val wanted = AnswerRequest(options.answers + 1, favourites, units, now, here, request.locale.region)
        val text = AnswerText(request.locale, printer, language.answers, unitText, request.rates, unitsIn)
        val answers = Converter(request.rates).answersTo(result, wanted).map(text::show).filterNot(::isQuery)
        val main = answers.first()
        val unnamed = places.mapNotNull { (it.selected as? ZoneReading)?.name }.distinct().filter { it !in main.text }
        return listOf(main.at(unnamed.joinToString("; "))) + answers.drop(1)
    }
}
