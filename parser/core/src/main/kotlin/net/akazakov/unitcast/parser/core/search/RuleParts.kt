package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.AdjacentTargetPart
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.UnitListPart
import net.akazakov.unitcast.parser.core.tree.Operator

/** The parts of all rules by the place where the search needs them, in the order of registration. */
internal class RuleParts(rules: List<ContextRule>) {
    private val parts: List<RulePart> = rules.flatMap { it.parts }

    val infix: Map<Level, List<InfixPart>> = parts.filterIsInstance<InfixPart>().groupBy { it.level }
    val signs: Map<Operator, List<SignPart>> = parts.filterIsInstance<SignPart>().groupBy { it.operator }
    val postfix: Map<PostfixLevel, List<PostfixPart>> = parts.filterIsInstance<PostfixPart>().groupBy { it.level }
    val literals: List<LiteralPart> = parts.filterIsInstance<LiteralPart>()
    val unitJoins: List<UnitJoinPart> = parts.filterIsInstance<UnitJoinPart>()
    val unitLists: List<UnitListPart> = parts.filterIsInstance<UnitListPart>()
    val conversions: List<ConversionPart> = parts.filterIsInstance<ConversionPart>()
    val hasAdjacentTargets: Boolean = AdjacentTargetPart in parts
    val targets: List<TargetPart> = parts.filterIsInstance<TargetPart>()

    /** Whether a rule recognizes this [word] by its form. */
    fun isWord(word: String): Boolean = literals.any { it.isWord(word) }

    /** The roles of the words that join two values or convert one. */
    val relations: Set<WordRole> =
        parts.mapNotNull { ((it as? InfixPart)?.trigger as? Trigger.Word)?.role }.toSet() +
            conversions.flatMap { it.roles }

    /** Every role that a rule listens to. */
    val roles: Set<WordRole> = parts.flatMap { it.roles }.toSet()
}
