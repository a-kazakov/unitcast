package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.evaluator.ExactEvaluator
import net.akazakov.unitcast.evaluator.ExactNumber
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.absolute
import java.math.BigDecimal
import java.math.BigInteger

/** An answer without rounding: a short [number] such as `√3/2`, and the name of the [unit] as the answer has it. */
public class ExactAnswer internal constructor(public val number: String, public val unit: String) {
    public val text: String = amountText(number, unit)

    override fun toString(): String = text
}

/** The exact forms of the answers to a query, whose meaning is this [tree]. */
internal class ExactAnswers(private val tree: Node, private val exact: ExactEvaluator) {
    /**
     * The exact number of an [answer], if that helps: the [shown] digits are rounded, and its form is short and says
     * more than the query itself. Neither the unit nor the way in which the query is written matters.
     */
    fun of(answer: Answer, shown: BigDecimal): ExactForm? {
        val value = exact.numberOf(tree, answer.oneUnit)
        val number = if (answer is Answer.Percent) value?.times(hundred) else value
        val isShown = number?.fraction?.absolute() == Fraction.of(shown)
        val form = if (number == null || isShown) null else ExactForm.of(number)
        return form?.takeIf { it.symbols != tree.symbols(answer)?.let(ExactForm::inOrder) }
    }
}

private val hundred = ExactNumber.of(Fraction.of(100))

/**
 * The symbols of a query that is written like an exact form of its [answer] already, such as `sqrt(3)/2`, or `null`.
 * So its amounts are in the unit of the answer.
 */
private fun Node.symbols(answer: Answer): List<String>? = when (this) {
    is NumberLiteral -> Fraction.of(value).takeIf { it.denominator == BigInteger.ONE }?.let { listOf("$it") }
    is ConstantValue -> constantSigns[constant]?.let(::listOf)
    is Quantity, is PerUnit, is Percent -> numberIn(answer)?.symbols(answer)
    is Convert, is Negate -> symbolsOf(parts, answer)
    is Binary if operator == Operator.Power -> powerOf(left, right, answer)
    is Binary -> symbolsOf(parts, answer)
    is Call -> degreeOf(this)?.let { rootSigns[it] }?.let { sign -> parts.first().symbols(answer)?.plus(sign) }
    else -> null
}

private val constantSigns = mapOf(Constant.Pi to PI, Constant.E to EULER)

/** The number of an amount that is in the unit of the [answer] already, such as `2/3 mi per hour`, or `null`. */
private fun Node.numberIn(answer: Answer): Node? = when (this) {
    is Quantity -> magnitude.takeIf { answer.isIn(unit.factors) }

    is PerUnit -> {
        val amount = value as? Quantity
        (amount?.magnitude ?: value).takeIf { answer.isIn(amount?.unit?.factors.orEmpty() + unit.factors) }
    }

    is Percent -> magnitude.takeIf { answer is Answer.Percent }

    else -> null
}

/** A small whole power, such as the square of pi, is the same as a product. */
private fun powerOf(base: Node, exponent: Node, answer: Answer): List<String>? {
    val literal = (exponent as? NumberLiteral)?.value
    val count = (1..LARGEST_POWER).find { literal?.compareTo(it.toBigDecimal()) == 0 } ?: return null
    return symbolsOf(List(count) { base }, answer)
}

private fun symbolsOf(parts: List<Node>, answer: Answer): List<String>? =
    parts.map { it.symbols(answer) ?: return null }.flatten()

/** Which root a [call] is, or `null` if it is none or calculates its degree. */
private fun degreeOf(call: Call): Int? = when (val signature = call.function.signature) {
    is Signature.Root -> signature.degree
    Signature.AnyRoot -> rootSigns.keys.find { Fraction.of(it.toBigDecimal()) == call.degree }
    else -> null
}

private val Call.degree: Fraction? get() = (parts.last() as? NumberLiteral)?.let { Fraction.of(it.value) }

/** Whether the unit of this answer has the same [factors]. */
private fun Answer.isIn(factors: List<UnitFactor>): Boolean =
    factors.map { it.unit to it.exponent } == oneUnit?.factors?.map { it.unit to it.exponent }

/** The unit of an answer that is one amount. An answer in several units can also have only one of them left. */
private val Answer.oneUnit: UnitExpression?
    get() = when (this) {
        is Answer.Quantity -> unit
        is Answer.Combined -> parts.singleOrNull()?.unit
        else -> null
    }
