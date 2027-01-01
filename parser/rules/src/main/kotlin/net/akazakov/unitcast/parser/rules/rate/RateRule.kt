package net.akazakov.unitcast.parser.rules.rate

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import java.math.BigDecimal

/**
 * The word `rate`, role `rate`: next to one unit without a fixed size, it asks what one of it is worth now.
 *
 * It comes at the beginning, perhaps with `of`, `from` or `for` after it, or after the unit, which may have `of`
 * before it.
 */
public object RateRule : ContextRule {
    private val rate = WordRole("rate")
    private val of = WordRole("of")
    private val openings = listOf("of", "from", "for").map(::WordRole)

    override val id: String = "rate"

    override val parts: List<RulePart> = listOf(LiteralPart((openings + rate).toSet(), ::read))

    private fun read(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, rate)
        return when {
            scope.start > 0 -> emptyList()
            word != null -> scope.unitsAfter(word.end)
            else -> scope.unitsBeforeWord()
        }
    }

    private fun LiteralScope.unitsAfter(index: Int): List<LiteralMatch> {
        val start = openings.firstNotNullOfOrNull { roleAt(index, it) }?.end ?: index
        return unitsAt(start).mapNotNull { oneOf(it) }
    }

    private fun LiteralScope.unitsBeforeWord(): List<LiteralMatch> =
        unitsAt(roleAt(start, of)?.end ?: start).mapNotNull { unit ->
            roleAt(unit.end, rate)?.let { oneOf(unit)?.upTo(it.end) }
        }

    private fun LiteralScope.oneOf(unit: ScopeMatch<WrittenUnit>): LiteralMatch? = unit.toLiteral { written ->
        val isOpen = written.expression.factors.singleOrNull()?.unit?.standard != null
        val one = Operand.number(BigDecimal.ONE, span(0, unit.end))
        if (isOpen) context.algebra.quantity(one, written) else null
    }
}
