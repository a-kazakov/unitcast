package net.akazakov.unitcast.parser.rules.interval

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.MomentAlgebra
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.howMany
import net.akazakov.unitcast.parser.core.token.untilAfter
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * The time between two moments, roles `from`, `to`, `until`, `until-after`, `between` and `and`.
 *
 * | Text | Result |
 * |---|---|
 * | `a to b`, `a until b` | b − a |
 * | `from a to b`, `from a until b` | b − a |
 * | `between a and b`, `a and b` | b − a |
 * | a unit and then `from a to b` or `between a and b`, at the beginning | the same in this unit |
 * | `9 to b`, `from 9 to b`, `9 - b`, `a to 5`, a and b times of day | the same: the number is an hour, or `9.30` |
 * | `from 9 to 17`, `9 until 17 until-after` | the same; from an hour after 12, both are times of the whole day |
 * | `until b` and a unit before it, at the beginning | b − now, in this unit; a time of day is the next one |
 * | `until b` at the beginning, `b until-after` | b − now; a time of day is the next one |
 * | `b how-many unit until-after` | the same in this unit |
 * | `a - b`, two times of day without a zone, a before b | b − a |
 *
 * If both are times of day without a zone and b is before a, b is on the next day. Two equal times are no
 * time apart. Anything but moments, days and times of day is incompatible.
 */
public object IntervalRule : ContextRule {
    private val from = WordRole("from")
    private val to = WordRole("to")
    private val until = WordRole("until")
    private val between = WordRole("between")
    private val and = WordRole("and")

    /** What else a word before a time can mean. */
    private val others = listOf(from, to, WordRole("in"), WordRole("at"), oclockBefore)

    override val id: String = "interval"

    override val parts: List<RulePart> =
        listOf(
            infix(to),
            infix(until),
            // Some languages say "between" after the two moments, or not at all.
            infix(and) { left, right -> left.type.isMoment && left.type == right.type },
            SignPart(Operator.Subtract) { context, left, right ->
                val end = PlainHours.of(right) ?: right
                context.moments.takeIf { it.isBareTime(left) && it.isBareTime(end) && left.isBefore(end) }
                    ?.interval(left, end)
            },
            LiteralPart(setOf(from, to, until)) { scope -> readPhrase(scope, from, listOf(to, until)) },
            LiteralPart(setOf(from, to, until)) { scope ->
                PlainHours.read(scope, scope.roleAt(scope.start, from)?.end ?: scope.start, listOf(to, until))
            },
            LiteralPart(setOf(until, untilAfter), ::readMarkedHours),
            LiteralPart(setOf(between, and)) { scope -> readPhrase(scope, between, listOf(and)) },
            LiteralPart(setOf(until), ::readFromNow),
            LiteralPart(setOf(until), ::readUntil),
            LiteralPart(emptySet(), ::readInUnit),
            PostfixPart(untilAfter, PostfixLevel.Neighbour, isAfterQuestion = true) { context, operand, word ->
                when {
                    operand.isNow(context) -> null

                    operand.type.isMoment -> context.untilNext(operand, word)

                    // Some languages say it twice: "until b how many zorks are left".
                    operand.isBetweenMoments() -> Outcome.Accepted(operand)

                    else -> null
                }
            },
        )

    private fun infix(role: WordRole, isPossible: (Operand, Operand) -> Boolean = { _, _ -> true }): RulePart =
        InfixPart(Trigger.Word(role), Level.Conversion, right = Level.Sum, isUnusual = true) { context, left, right ->
            if (isPossible(left, right)) interval(context.moments, left, right) else null
        }

    /** A whole number after a time of day is an hour. A unit of duration after it is no part of it. */
    private fun interval(moments: MomentAlgebra, start: Operand, end: Operand): Outcome? {
        val isTime = moments.isBareTime(start)
        val hour = if (isTime) PlainHours.after(start, end) else null
        val isDuration = end.node is Quantity && end.type.dimension == moments.duration
        return if (isTime && isDuration) null else moments.interval(start, hour ?: end)
    }

    private fun Operand.isBefore(other: Operand): Boolean = (node as TimeOfDay).time < (other.node as TimeOfDay).time

    /** The time from now to a day or a time, if the word means nothing else before it. */
    private fun readUntil(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, until)?.takeIf { word ->
            scope.start == 0 && others.none { scope.roleAt(0, it)?.end == word.end }
        } ?: return emptyList()
        val span = scope.span(0, word.end)
        return scope.expressionsAt(word.end).mapNotNull { end ->
            end.toLiteral { if (it.type.isMoment) scope.context.untilNext(it, span) else null }
        }
    }

    /** A unit, perhaps after "how many", and then a phrase for the time from one moment to another. */
    private fun readInUnit(scope: LiteralScope): List<LiteralMatch> {
        if (scope.start > 0) return emptyList()
        val first = scope.roleAt(0, howMany)?.end ?: 0
        val units = if (scope.isHourAt(first)) emptyList() else scope.unitsAt(first)
        return units.flatMap { unit ->
            // A word for the hour behind a time belongs to it, even if it is also a unit.
            val times = scope.expressionsAt(unit.end).filter { scope.roleAt(it.end, PlainHours.oclock) == null }
            times.mapNotNull { time ->
                unit.toLiteral(time) { shown, value ->
                    val target = shown.toTarget()?.takeIf { value.isBetweenMoments() }
                    target?.let { scope.context.algebra.convert(value, it, scope.span(0, time.end)) }
                }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    private fun Operand.isBetweenMoments(): Boolean = type.kind == ValueType.Kind.Quantity &&
        (node as? Binary)?.left.let { it is DateValue || it is Moment || it is TimeOfDay }

    /** The time from now, or from today before a day, as in `zorks until b`. */
    private fun readFromNow(scope: LiteralScope): List<LiteralMatch> =
        if (scope.start > 0) emptyList() else scope.unitsAt(0).flatMap { unit -> readFromNow(scope, unit) }

    private fun readFromNow(scope: LiteralScope, unit: ScopeMatch<WrittenUnit>): List<LiteralMatch> {
        val word = scope.roleAt(unit.end, until) ?: return emptyList()
        val here = scope.span(0, word.end)
        return scope.expressionsAt(word.end).mapNotNull { end ->
            unit.toLiteral(end) { shown, value ->
                val target = shown.toTarget()?.takeIf { value.type.isMoment }
                target?.let {
                    scope.context.untilNext(value, here).then { time ->
                        scope.context.algebra.convert(time, it, scope.span(0, end.end))
                    }
                }
            }
        }
    }

    /** Two numbers, each with its word behind it, and perhaps one for the hour before them. */
    private fun readMarkedHours(scope: LiteralScope): List<LiteralMatch> {
        val start = scope.roleAt(scope.start, oclockBefore)?.takeIf { it.value == null }?.end ?: scope.start
        val middle = scope.roleAt(start + 1, until)?.end
        val end = middle?.let { scope.roleAt(it + 1, untilAfter)?.end } ?: return emptyList()
        val (first, last) = listOf(start, middle).map(scope::token)
        val time = if (first is Token.Number && last is Token.Number) {
            betweenHours(scope.context.moments, first.toOperand(), last.toOperand())
        } else {
            null
        }
        return listOfNotNull(time?.let { LiteralMatch(end, it) })
    }

    /** The time between two hours. An hour that no other clock has is one of the whole day, and so is the other one. */
    private fun betweenHours(moments: MomentAlgebra, first: Operand, last: Operand): Outcome? {
        val start = if (last.type.isPlain) PlainHours.of(first) else null
        return start?.let { interval(moments, it, PlainHours.endAfter(first, last) ?: last) }
    }

    /** A phrase that [opens] with one word and has one of the [middles] between its two moments. */
    private fun readPhrase(scope: LiteralScope, opens: WordRole, middles: List<WordRole>): List<LiteralMatch> {
        val first = scope.roleAt(scope.start, opens) ?: return emptyList()
        return scope.expressionsAt(first.end).flatMap { start ->
            if (scope.token(start.end) is Token.End) {
                listOf(LiteralMatch(start.end, Outcome.Rejected(Reason.Incomplete)))
            } else {
                middles.mapNotNull { scope.roleAt(start.end, it) }
                    .flatMap { scope.expressionsAt(it.end) }
                    .mapNotNull { end ->
                        start.toLiteral(end) { first, last ->
                            val moments = scope.context.moments
                            val hours = if (opens == from) betweenHours(moments, first, last) else null
                            hours ?: interval(moments, first, last)
                        }
                    }
            }
        }
    }
}

private fun Token.Number.toOperand() = Operand(NumberLiteral(value, digits, span), ValueType.Number)

private fun Operand.isNow(context: RuleContext): Boolean =
    (node as? Moment)?.let { it.zone to it.dateTime } == context.here to context.now.toLocalDateTime()

/** The time from now, or from today before a day, to the next [end], for the word at [span]. */
private fun RuleContext.untilNext(end: Operand, span: Span): Outcome {
    val dateTime = now.toLocalDateTime()
    val start = if (end.node is DateValue) {
        Operand(DateValue(dateTime.toLocalDate(), span), ValueType.Day)
    } else {
        Operand(Moment(dateTime, here, span), ValueType.Moment)
    }
    return moments.interval(start, moments.next(end))
}

/** Whether a time begins at [index] with a word for the hour, which can also be a unit. */
private fun LiteralScope.isHourAt(index: Int): Boolean {
    val word = roleAt(index, oclockBefore)
    return word != null && (token(word.end) is Token.Number || numberWordAt(word.end) != null)
}

private val oclockBefore = WordRole("oclock-before")
