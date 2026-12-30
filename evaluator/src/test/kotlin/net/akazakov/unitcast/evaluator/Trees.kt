package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import org.junit.jupiter.api.Assertions.assertEquals
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

// Small trees without the parser, which this module must not know about. The spans only matter where a test sets them.

internal val nowhere = Span(0, 0)
internal val losAngeles = NamedZone(ZoneId.of("America/Los_Angeles"), "Pacific")
internal val evaluator =
    Evaluator(ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8"))), losAngeles)

internal fun number(text: String): Node = NumberLiteral(BigDecimal(text), text, nowhere)

/** A quantity such as `5 mile/hour`. */
internal fun quantity(text: String): Node =
    Quantity(number(text.substringBefore(' ')), UnitData.expression(text.substringAfter(' ')), nowhere)

internal fun percent(text: String): Node = Percent(number(text), nowhere)

internal fun call(function: MathFunction, vararg arguments: Node): Node = Call(function, arguments.toList(), nowhere)

internal fun moment(text: String, zone: NamedZone = losAngeles): Node = Moment(LocalDateTime.parse(text), zone, nowhere)

internal operator fun Node.plus(other: Node): Node = Binary(Operator.Add, this, other, nowhere)

internal operator fun Node.minus(other: Node): Node = Binary(Operator.Subtract, this, other, nowhere)

internal operator fun Node.times(other: Node): Node = Binary(Operator.Multiply, this, other, nowhere)

internal operator fun Node.div(other: Node): Node = Binary(Operator.Divide, this, other, nowhere)

internal operator fun Node.unaryMinus(): Node = Negate(this, nowhere)

internal infix fun Node.power(exponent: Node): Node = Binary(Operator.Power, this, exponent, nowhere)

internal infix fun Node.into(unit: String): Node = Convert(this, Target.Unit(UnitData.expression(unit)), nowhere)

internal fun amount(tree: Node): Amount = (evaluator.evaluate(tree) as Evaluation.Success).result as Amount

internal fun point(tree: Node): PointInTime = (evaluator.evaluate(tree) as Evaluation.Success).result as PointInTime

internal fun reason(tree: Node): EvaluationError.Reason = (evaluator.evaluate(tree) as Evaluation.Failure).error.reason

/** The value of an amount that is an ordinary number. */
internal fun real(tree: Node): Fraction = checkNotNull(amount(tree).value.realOrNull())

/** The key of the source unit, or `null`. */
internal fun sourceOf(tree: Node): String? = (amount(tree).source as? Target.Unit)?.expression?.key()

/** Both trees are worth exactly the same. */
internal fun assertSame(expected: Node, actual: Node) {
    assertEquals(amount(expected).value, amount(actual).value)
    assertEquals(amount(expected).dimension, amount(actual).dimension)
}

internal fun decimal(text: String): Fraction = Fraction.of(BigDecimal(text))
