package net.akazakov.unitcast.parser.rules.mixed

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.Follower
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import java.math.BigDecimal

/**
 * Fractions and mixed numbers, without any word: `1/2`, `½`, `1 1/2` and `1½`.
 *
 * - The parts of a fraction are whole numbers around a slash without spaces.
 * - A whole number, a space or the word `and`, and a fraction smaller than one is their sum. A fraction with the
 *   denominator zero counts too, so that the division by zero is found later.
 * - `a/b` stays a division if one of its numbers belongs to something else first: after `/` or `^`, also with
 *   a sign between them, and before `/` without a space, `^`, `!` or `(`. After `/` and a space it is still a
 *   fraction if a word follows it that is no operator.
 * - An exponent, letters that multiply, and a percent sign (role `percent`) without a space belong to b in `a/b`,
 *   but to the whole of a mixed number.
 *
 * The rule only looks at the kinds of the tokens. It has no operands and never fails; without a match, the
 * numbers and the slash keep their usual meaning.
 */
public object MixedNumberRule : ContextRule {
    private val percent = WordRole("percent")
    private val and = WordRole("and")

    override val id: String = "mixed"

    override val parts: List<RulePart> = listOf(LiteralPart(setOf(percent, and), ::readNumbers))

    private class Part(val end: Int, val numerator: BigDecimal, val denominator: BigDecimal)

    private fun readNumbers(scope: LiteralScope): List<LiteralMatch> {
        val start = scope.start
        return if (scope.token(start) is Token.VulgarFraction) {
            listOfNotNull(partAt(scope, start)).map { LiteralMatch(it.end, divide(scope, start, it)) }
        } else {
            listOfNotNull(readMixed(scope), readFraction(scope))
        }
    }

    private fun readMixed(scope: LiteralScope): LiteralMatch? {
        val whole = scope.wholeAt(scope.start)
        val index = scope.roleAt(scope.start + 1, and)?.end ?: (scope.start + 1)
        val next = scope.token(index)
        val isApart = next is Token.VulgarFraction || next.spaceBefore
        val part = partAt(scope, index)?.takeIf { isApart && it.isBelowOne() && !isInChain(scope, it.end) }
        return if (whole == null || part == null) {
            null
        } else {
            val number = Operand(NumberLiteral(whole.value, whole.digits, whole.span), ValueType.Number)
            LiteralMatch(part.end, divide(scope, index, part).then { scope.context.algebra.add(number, it) })
        }
    }

    private fun readFraction(scope: LiteralScope): LiteralMatch? = partAt(scope, scope.start)
        ?.takeIf { !isInChain(scope, it.end) && !belongsToLast(scope, it.end) && isFractionAfter(scope, it.end) }
        ?.let { LiteralMatch(it.end, divide(scope, scope.start, it)) }

    /** What stands before the fraction, and the word after it, decide whether it is a part of a division. */
    private fun isFractionAfter(scope: LiteralScope, end: Int): Boolean {
        val next = scope.token(end)
        val isBeforeWord = next is Token.Word || (next is Token.Symbol && next.text !in SIGNS)
        val before = (scope.start - 1 downTo 0).firstOrNull { !scope.isSign(it, "+-") } ?: return true
        return when ((scope.token(before) as? Token.Symbol)?.text) {
            "/" -> isBeforeWord && scope.followerAt(end) == null && scope.token(before + 1).spaceBefore
            "^" -> false
            else -> true
        }
    }

    private fun isInChain(scope: LiteralScope, index: Int): Boolean {
        val next = scope.token(index) as? Token.Symbol
        return when (next?.text) {
            "/" -> !next.spaceBefore
            "^", "!", "(" -> true
            else -> false
        }
    }

    /** Whether an exponent, letters that multiply or a percent sign at [index] belong to the denominator alone. */
    private fun belongsToLast(scope: LiteralScope, index: Int): Boolean =
        scope.followerAt(index) == Follower.NumberPart ||
            (!scope.token(index).spaceBefore && scope.roleAt(index, percent) != null)

    private fun LiteralScope.isSign(index: Int, signs: String): Boolean =
        (token(index) as? Token.Symbol)?.let { it.text in signs } == true

    private fun partAt(scope: LiteralScope, index: Int): Part? {
        val sign = scope.token(index) as? Token.VulgarFraction
        val numerator = scope.wholeAt(index)
        val slash = scope.token(index + 1)
        val denominator = scope.wholeAt(index + 2)
        val isSlash = slash is Token.Symbol && slash.text == "/" && !slash.spaceBefore
        return when {
            sign != null -> Part(index + 1, sign.numerator.toBigDecimal(), sign.denominator.toBigDecimal())
            numerator == null || denominator == null -> null
            isSlash && !denominator.spaceBefore -> Part(index + 3, numerator.value, denominator.value)
            else -> null
        }
    }

    private fun Part.isBelowOne(): Boolean = numerator < denominator || denominator.signum() == 0

    private fun divide(scope: LiteralScope, start: Int, part: Part): Outcome {
        val span = scope.span(start, part.end)
        return scope.context.algebra.divide(
            Operand.number(part.numerator, span),
            Operand.number(part.denominator, span),
        )
    }

    private fun LiteralScope.wholeAt(index: Int): Token.Number? =
        (token(index) as? Token.Number)?.takeIf { it.isPlainInteger }

    /** Signs that cannot belong to a word. */
    private const val SIGNS = "+-*/^!(),;\u2192"
}
