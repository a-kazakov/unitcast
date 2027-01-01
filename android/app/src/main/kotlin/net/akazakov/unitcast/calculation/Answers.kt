package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.bindings.Button
import net.akazakov.unitcast.bindings.CopyText
import net.akazakov.unitcast.bindings.Exact
import net.akazakov.unitcast.bindings.Menu
import net.akazakov.unitcast.bindings.Output
import net.akazakov.unitcast.bindings.Parsed
import net.akazakov.unitcast.bindings.Row
import net.akazakov.unitcast.bindings.Span

typealias UnitWord = Button
typealias WordChoice = Menu
typealias ParsedLine = Parsed
typealias ExactAnswer = Exact

/** An immutable snapshot for Compose. Copy texts and labels are ready when the answer arrives. */
class ShownAnswer(
    val kind: Kind,
    val number: String,
    val unit: String = "",
    val key: String? = null,
    val units: List<String> = listOfNotNull(key),
    val numbers: List<Span> = if (unit.isEmpty()) emptyList() else listOf(Span(0, number.length)),
    val roundedAt: Int? = null,
    val exact: ExactAnswer? = null,
    val text: String = listOf(number, unit).filter(String::isNotEmpty).joinToString(" "),
    val label: String = text,
    val copies: List<AnswerCopy> = listOf(AnswerCopy(AnswerCopy.Way.Number, number)),
    private val precise: () -> List<AnswerCopy> = { emptyList() },
    val mayBePrecise: Boolean = false,
) {
    val hasCopyWays: Boolean get() = copies.size > 1 || (mayBePrecise && roundedAt != null)

    fun preciseCopies(): List<AnswerCopy> = precise()

    override fun toString(): String = label

    enum class Kind { Quantity, Combined, Number, Percent, Digits, LocalTime, FromNow, Unix }
}

class AnswerCopy(val way: Way, val text: String, val shown: String = text, val digits: Int = 0) {
    enum class Way { Number, Exact, WithUnits, Formatted, Iso, IsoUtc, Unix, Decimals, Precise }
}

sealed interface Response {
    class Answered(
        val parsed: ParsedLine,
        val alternatives: List<WordChoice>,
        val answers: List<ShownAnswer>,
        val usesRates: Boolean,
        val units: List<String>,
        val languages: Set<String>,
        val readings: List<PickedReading>,
        val hasManyTargets: Boolean,
    ) : Response

    class Failure(val reason: String, val span: Span) : Response
}

private fun CopyText.present() = AnswerCopy(AnswerCopy.Way.valueOf(way), text, shown, digits)

private fun Row.present(precise: () -> List<CopyText>) = ShownAnswer(
    ShownAnswer.Kind.valueOf(kind),
    number,
    unit,
    key,
    units,
    numbers,
    roundedAt,
    exact,
    text,
    label,
    copies.map { it.present() },
    { precise().map { it.present() } },
    mayBePrecise,
)

internal fun Output.response(
    precise: (Int) -> List<CopyText> = { answers[it].precision?.copies().orEmpty() },
): Response {
    error?.let { return Response.Failure(it.reason, it.span) }
    return Response.Answered(
        checkNotNull(parsed),
        menus,
        answers.mapIndexed { index, row -> row.present { precise(index) } },
        usesRates,
        units,
        languages.toSet(),
        readings.mapNotNull(PickedReading::decoded),
        manyTargets,
    )
}

/** A hidden operator is represented by the sign between the surrounding printed segments. */
internal fun ParsedLine.placeOf(word: Span): Span? {
    val own = segments.filter {
        it.source.start <= word.start && word.end <= it.source.end &&
            it.printed.start < it.printed.end
    }
        .minByOrNull { it.source.end - it.source.start }
    if (own != null) return own.printed
    val before = segments.filter { it.source.end <= word.start }.maxByOrNull { it.source.end }?.printed
    val after = segments.filter { it.source.start >= word.end }.minByOrNull { it.source.start }?.printed
    val sign = listOfNotNull(before, after).sortedBy { it.start }.takeIf { it.size == 2 }
        ?.let { (left, right) ->
            (left.end..<right.start).findLast {
                val char = text[it]
                !char.isLetterOrDigit() && !char.isWhitespace() && char !in "()"
            }
        }
    return sign?.let { Span(it, it + 1) } ?: before ?: after
}
