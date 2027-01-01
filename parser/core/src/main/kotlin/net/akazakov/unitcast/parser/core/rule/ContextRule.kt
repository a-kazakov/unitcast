package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Operator
import java.time.ZonedDateTime

/**
 * A rule for one context-dependent word or family of phrases.
 *
 * The parser core knows this interface and nothing about its implementations. Each implementation
 * lives in its own package of the rules module and is registered in one list there. The core tries
 * every part that listens to a word, and the types of the operands decide which one applies.
 */
public interface ContextRule {
    /** Stable identifier of the rule, unique among registered rules. */
    public val id: String

    /** The places in the grammar where the rule takes part. */
    public val parts: List<RulePart>
}

/** One place in the grammar where a rule takes part. */
public sealed interface RulePart {
    /** The roles of the words that this part listens to. */
    public val roles: Set<WordRole>
}

/** Joins the values on both sides of a word. */
public class InfixPart(
    public val trigger: Trigger,
    /** How tightly the word binds. The left side is anything of this level or a tighter one. */
    public val level: Level,
    /** The loosest level on the right side. */
    public val right: Level,
    /**
     * Whether no reading may split the right side: if this part has a meaning for it, or refuses it, the
     * word does not take only the beginning of it.
     */
    public val isWhole: Boolean = false,
    /** Whether the word usually stands before something else, so that an equally likely reading goes first. */
    public val isUnusual: Boolean = false,
    /**
     * Whether the word may stand between an amount for each one and how many there are, which is the total for all
     * rules, see [totalOfEach]. No other part is asked about an amount for each one.
     */
    public val makesTotal: Boolean = false,
    /** Whether the word can have this meaning where the scope starts. This is asked before the right side is read. */
    public val isPossibleAt: (scope: LiteralScope) -> Boolean = { true },
    /**
     * The token up to which the phrase goes, for a scope that starts behind the right side, or `null` if something else
     * stands there than the part needs.
     */
    public val endOf: (scope: LiteralScope) -> Int? = { it.start },
    /** The meaning of the two sides together, or `null` if this part has nothing to say about them. */
    public val combine: (context: RuleContext, left: Operand, right: Operand) -> Outcome?,
) : RulePart {
    override val roles: Set<WordRole> = when (trigger) {
        is Trigger.Word -> setOf(trigger.role) + trigger.next
        is Trigger.Postposed -> setOf(trigger.role)
        Trigger.Adjacent -> emptySet()
    }
}

/** Changes what an arithmetic sign means for some operands. */
public class SignPart(
    public val operator: Operator,
    /** The meaning of the two sides together, or `null` if the usual arithmetic applies. */
    public val combine: (context: RuleContext, left: Operand, right: Operand) -> Outcome?,
) : RulePart {
    override val roles: Set<WordRole> = emptySet()
}

/** A word that stands after a value. */
public class PostfixPart(
    public val role: WordRole,
    public val level: PostfixLevel,
    /** Whether a question for a unit may stand before the word. It is the unit of the result then. */
    public val isAfterQuestion: Boolean = false,
    /** The meaning of the value with the word at `word` after it, or `null` if there is none. */
    public val apply: (context: RuleContext, operand: Operand, word: Span) -> Outcome?,
) : RulePart {
    override val roles: Set<WordRole> = setOf(role)
}

/** A phrase that is a value by itself. If one matches, the core does not read a plain number there. */
public class LiteralPart(
    override val roles: Set<WordRole>,
    /** Whether a word that no data knows can be one of the phrase, by the look of it. */
    public val isWord: (word: String) -> Boolean,
    /** All ways to read a value that starts where the scope starts. */
    public val read: (scope: LiteralScope) -> List<LiteralMatch>,
) : RulePart {
    public constructor(roles: Set<WordRole>, read: (scope: LiteralScope) -> List<LiteralMatch>) :
        this(roles, isWord = { false }, read)
}

/** A word between two units without a number, which divides the first by the second. */
public class UnitJoinPart(
    public val role: WordRole,
    /** Whether the word is no join at the end of the query or before a conversion, where it belongs to the value. */
    public val canEnd: Boolean = false,
) : RulePart {
    override val roles: Set<WordRole> = setOf(role)
}

/** A word that converts the value on its left into the target on its right. */
public class ConversionPart(public val role: WordRole) : RulePart {
    override val roles: Set<WordRole> = setOf(role)
}

/** What may stand between two units of one target, besides nothing: one of the [signs], the word, or both. */
public class UnitListPart(public val role: WordRole, public val signs: Set<String>) : RulePart {
    override val roles: Set<WordRole> = setOf(role)
}

/**
 * Makes a target without a word before it one. It has to end the query and to fit the value before it.
 */
public data object AdjacentTargetPart : RulePart {
    override val roles: Set<WordRole> = emptySet()
}

/** A form of the answer other than a unit. */
public class TargetPart(
    override val roles: Set<WordRole>,
    /** Whether it means something else directly after a value, so that it is a target only after a word or a sign. */
    public val needsWord: Boolean = false,
    /** All targets that start where the scope starts. */
    public val read: (scope: LiteralScope) -> List<TargetMatch>,
) : RulePart

/** What has to stand between the operands of an [InfixPart]. */
public sealed interface Trigger {
    /** A word between the two sides, and the words that have to follow it directly. */
    public class Word(public val role: WordRole, public val next: List<WordRole> = emptyList()) : Trigger

    /**
     * A word behind the right side, which then has to start with a number: `5 bloops 3 blips word`. The [sign], if
     * there is one, stands before the right side.
     */
    public class Postposed(public val role: WordRole, public val sign: Operator? = null) : Trigger

    /** Nothing. The right side then has to start with a number. */
    public data object Adjacent : Trigger
}

/** How tightly parts of a query stick together, the loosest first. */
public enum class Level {
    /** The answer as a whole: conversions and intervals. */
    Conversion,

    /** Terms. */
    Sum,

    /** Factors. */
    Product,

    /** Phrases that bind to the next value only, such as a part of something. */
    Phrase,

    /** A value with its sign. */
    Unary,

    /** Quantities next to each other. */
    Neighbour,

    /** The parts of one moment. */
    Join,

    /** A number with its unit, its exponent and its postfixes. */
    Power,
}

public enum class PostfixLevel {
    /** Directly after a number without a unit. */
    Number,

    /** After a chain of neighbouring quantities. */
    Neighbour,
}

/** What the meaning of a query may depend on besides its text. */
public class RuleContext internal constructor(
    /** The current moment in the zone of the user. */
    public val now: ZonedDateTime,
    /** The zone of the user. */
    public val here: NamedZone,
    public val algebra: Algebra,
    public val moments: MomentAlgebra,
    public val functions: FunctionCalls,
    public val language: LanguagePack,
    private val catalog: UnitCatalog,
) {
    internal val usualDenominators: Set<Dimension> get() = catalog.usualDenominators

    /** How many units a value of this [type] needs: none for a number, and one for what a single unit measures. */
    internal fun unitsIn(type: ValueType): Int = when {
        type.isPlain -> 0
        type.kind != ValueType.Kind.Quantity || type.dimension in catalog.dimensions -> 1
        else -> type.numerators.size + type.denominators.size
    }

    /** Whether two quantities of this [dimension] can be the sides of something that has a unit of its own. */
    public fun isSide(dimension: Dimension): Boolean = dimension * dimension in catalog.dimensions
}
