package net.akazakov.unitcast.parser.rules.share

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.isBelowOne

/**
 * Which part of a whole something is, roles `share`, `share-of`, `share-after`, `out-of` and `of`.
 *
 * | Text | Result |
 * |---|---|
 * | `share p of w`, `p of w share` | p ÷ w as a percentage |
 * | `share-of w p`, `p share-of w` | the same |
 * | `w share-after p`, `p w share-after` | the same |
 * | `p in percent of w`, with any word for a conversion | the same |
 * | `p of w` for a number p, before a conversion to `percent` at the end | p ÷ w |
 * | `p of w` for two quantities of one dimension | p ÷ w |
 * | `p out-of w` | p ÷ w |
 *
 * Without such a question, `p of w` stays a product for a number p. So does a part that the text says without digits,
 * such as a half of w.
 */
public object ShareRule : ContextRule {
    private val share = WordRole("share")
    private val shareOf = WordRole("share-of")
    private val shareAfter = WordRole("share-after")
    private val outOf = WordRole("out-of")
    private val of = WordRole("of")
    private val percent = WordRole("percent")
    private const val MAX_PART_TOKENS = 10
    private val conversions = listOf(WordRole("in"), WordRole("to"), WordRole("into"))

    override val id: String = "share"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(share, of), ::readQuestion),
            LiteralPart(setOf(shareOf), ::readWholeFirst),
            question(Trigger.Word(shareOf)) { part, whole -> part to whole },
            question(Trigger.Word(shareAfter)) { whole, part -> part to whole },
            question(Trigger.Postposed(shareAfter)) { part, whole -> part to whole },
            InfixPart(Trigger.Word(outOf), Level.Phrase, right = Level.Phrase) { context, part, whole ->
                context.algebra.divide(part, whole)
            },
            InfixPart(Trigger.Word(of), Level.Phrase, right = Level.Phrase) { context, part, whole ->
                val areQuantities = listOf(part, whole).all { it.type.kind == ValueType.Kind.Quantity }
                val areAlike = areQuantities && part.type.dimension == whole.type.dimension
                if (areAlike) context.algebra.divide(part, whole) else null
            },
        ) + listOf(Level.Phrase, Level.Sum).flatMap(::partsOf) +
            conversions.map { question(Trigger.Word(it, next = listOf(percent, of))) { part, whole -> part to whole } }

    private fun question(trigger: Trigger, order: (Operand, Operand) -> Pair<Operand, Operand>): RulePart =
        InfixPart(trigger, Level.Conversion, right = Level.Sum) { context, left, right ->
            val (part, whole) = order(left, right)
            context.shareOf(part, whole)
        }

    private fun RuleContext.shareOf(part: Operand, whole: Operand): Outcome = algebra.divide(part, whole).then {
        algebra.convert(it, Target.Percent, part.node.span.union(whole.node.span))
    }

    /** The question and then the part `of` the whole. */
    private fun readQuestion(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, share) ?: return emptyList()
        return scope.expressionsAt(word.end).flatMap { part ->
            val wholes = scope.roleAt(part.end, of)?.let { scope.expressionsAt(it.end) }.orEmpty()
            wholes.mapNotNull { whole -> part.toLiteral(whole) { first, all -> scope.context.shareOf(first, all) } }
        }
    }

    private fun readWholeFirst(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, shareOf) ?: return emptyList()
        return scope.expressionsAt(word.end).flatMap { whole ->
            val parts = if (scope.token(whole.end) is Token.End) emptyList() else scope.expressionsAt(whole.end)
            parts.mapNotNull { whole.toLiteral(it) { all, part -> scope.context.shareOf(part, all) } }
        }
    }

    /** A number `of` a whole of the level [right], before a conversion or with a question behind it. */
    private fun partsOf(right: Level): List<RulePart> = listOf(
        partOf(right, endOf = { scope -> scope.start.takeIf { scope.convertsToPercent() } }) { context, part, whole ->
            context.algebra.divide(part, whole)
        },
        partOf(right, endOf = { scope -> scope.roleAt(scope.start, share)?.takeIf { scope.isLast(it) }?.end }) {
                context,
                part,
                whole,
            ->
            context.shareOf(part, whole)
        },
    )

    private fun partOf(
        right: Level,
        endOf: (LiteralScope) -> Int?,
        ratio: (RuleContext, part: Operand, whole: Operand) -> Outcome,
    ): RulePart = InfixPart(
        Trigger.Word(of),
        Level.Phrase,
        right,
        isPossibleAt = { right == Level.Phrase || it.isAfterFirstValue() },
        endOf = endOf,
    ) { context, part, whole ->
        val isNumber = part.type.kind == ValueType.Kind.Number && !part.isWrittenPart()
        if (isNumber) ratio(context, part, whole) else null
    }

    /**
     * Whether the query or a parenthesis begins so few tokens before the word that only one value stands between. A
     * value in parentheses counts as one token. Then the whole is everything up to the question, and there are only few
     * such words, however long the query is.
     */
    private fun LiteralScope.isAfterFirstValue(): Boolean {
        val beginnings = generateSequence(start) { beginningOfValueBefore(it) }.take(MAX_PART_TOKENS + 1)
        return beginnings.any { it == 0 || isSign(it - 1, "(") }
    }

    /** Where the token before [end] begins, or the parentheses that end there. The query begins before all others. */
    private fun LiteralScope.beginningOfValueBefore(end: Int): Int? {
        var depth = 0
        return (end - 1 downTo 0).firstOrNull { index ->
            if (isSign(index, ")")) depth++
            if (isSign(index, "(")) depth--
            depth <= 0
        }
    }

    private fun LiteralScope.isSign(index: Int, sign: String): Boolean =
        token(index).let { it is Token.Symbol && it.text == sign }

    private fun LiteralScope.convertsToPercent(): Boolean =
        conversions.mapNotNull { roleAt(start, it)?.end }.mapNotNull { roleAt(it, percent) }.any { isLast(it) }

    /** Whether nothing follows the [word] in the query or in the parentheses around it. */
    private fun LiteralScope.isLast(word: WordMatch<Int?>): Boolean =
        token(word.end) is Token.End || isSign(word.end, ")")
}

/**
 * Whether this is a part of one, maybe a negative one, that the text says in words, with a sign of its own or as a
 * fraction such as `1/2`. None of them has digits of its own in the tree, and both numbers of a fraction stand for all
 * of its text, but those of a division only for their own.
 */
private fun Operand.isWrittenPart(): Boolean {
    val number = generateSequence(node) { (it as? Negate)?.operand }.last()
    val isFraction = number is Binary && number.operator == Operator.Divide &&
        number.left.hasNoDigits && number.right.hasNoDigits && number.left.span == number.right.span
    return (isFraction || number.hasNoDigits) && number.isBelowOne()
}

private val Node.hasNoDigits: Boolean get() = this is NumberLiteral && written == null
