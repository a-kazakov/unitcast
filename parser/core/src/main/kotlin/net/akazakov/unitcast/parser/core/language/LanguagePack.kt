package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

/**
 * The words that a query can have, as data: those of each language, and what all of them share.
 *
 * A phrase is one or more words, numbers and signs, written as in a query. Case does not matter unless a
 * property says so. A phrase may appear in several lists; the parser then tries all its meanings. If two languages have
 * different ones, it decides for each word of a query which language goes first.
 *
 * `_x` is an ending and `x_` a beginning that is written together with another word. After a number or a sign, an
 * ending needs no word.
 */
public interface LanguagePack {
    /** The most important language first. */
    public val languages: List<LanguageWords>

    /** The names of functions that every language knows. The parsed line shows the first one of each. */
    public val functions: List<FunctionName>

    /** The first phrase of each constant is the one that the parsed line shows. */
    public val constants: List<ConstantName>
    public val numberSyntax: NumberSyntax
    public val zones: ZoneNames
    public val units: UnitNames

    /** Signs at the end of a query that have no meaning. */
    public val ignoredEndings: Set<String>
    public val printed: PrintedWords
}

/** The words of one language. */
public interface LanguageWords {
    /** Stands for this language in a query and in the spellings of the catalog. */
    public val code: String

    /** The words that context rules listen to, and the silent ones, which the parser leaves out. */
    public val roles: List<RoleWord>

    /** Words for arithmetic operations. The signs are part of the grammar and not listed. */
    public val operators: List<OperatorWord>

    /** Words after a value or a unit that raise it to a power. */
    public val powerSuffixes: List<PowerWord>

    /** Words before a unit that raise it to a power. */
    public val powerPrefixes: List<PowerWord>

    /** More names of functions. */
    public val functions: List<FunctionName>
    public val numberWords: List<NumberWord>
    public val numberSuffixes: List<NumberSuffix>
    public val calendar: CalendarWords
}

/** The part that a word plays for a context rule. Each rule documents the roles that it understands. */
@JvmInline
public value class WordRole(public val id: String)

public class RoleWord(
    public val phrase: String,
    public val role: WordRole,
    /** A number that belongs to the word, such as the radix of a number base. */
    public val value: Int? = null,
    /** `true` if the phrase has the role only in this mix of upper and lower case. */
    public val caseSensitive: Boolean = false,
)

public class OperatorWord(public val phrase: String, public val operator: Operator)

public class PowerWord(public val phrase: String, public val exponent: Int)

public class FunctionName(
    public val phrase: String,
    public val function: MathFunction,
    /** The last argument if the text has one less, such as the usual base of a logarithm. */
    public val lastArgument: BigDecimal? = null,
    /** Whether a number directly after the name is the last argument. The parsed line then writes it there. */
    public val isIndexed: Boolean = false,
    /** Whether the name stands after its argument. */
    public val isAfter: Boolean = false,
) {
    /** Whether it is a sign, such as `√`, which belongs to the number directly after it, and no word. */
    public val isSign: Boolean = phrase.none(Char::isLetterOrDigit)
}

public class ConstantName(
    public val phrase: String,
    public val constant: Constant,
    /** Whether it is the size of an angle, so that a number next to it counts the unit for this. */
    public val isCircular: Boolean = false,
)

/** A word or a phrase for a number. */
public class NumberWord(
    public val text: String,
    /** The number itself; for a [NumberWordKind.Fraction] its denominator. */
    public val value: BigDecimal,
    public val kind: NumberWordKind,
)

/** How a number word combines with its neighbours. */
public enum class NumberWordKind {
    /** Zero to nineteen, and what is one word below a hundred, such as thirty-one. */
    Unit,

    /** Twenty, thirty and so on. */
    Ten,
    Hundred,

    /** Several hundreds in one word. */
    Hundreds,
    Dozen,

    /** A power of a thousand, or another large number that multiplies what stands before it. */
    Scale,

    /** A power of ten thousand, which multiplies all smaller scales before it. */
    Myriad,

    /** The name of a part, such as a third. */
    Fraction,
}

/**
 * Letters after the digits that multiply a number. They do so next to a unit, which stands before the number or after
 * the letters, in any case and with or without a space.
 */
public class NumberSuffix(
    public val text: String,
    public val factor: BigDecimal,
    /** `true` if this very text after the digits needs no unit. */
    public val standsAlone: Boolean = false,
)

/** Letters inside numbers. */
public class NumberSyntax(
    /** Letters that start a decimal exponent. The parsed line uses the first one. */
    public val exponentMarks: List<Char>,
    /** Radix by the letter that follows a leading zero, in lower case. */
    public val radixPrefixes: Map<Char, Int>,
)

/** Names of months, 1 to 12, and of days of the week, 1 to 7 as in ISO 8601. Keys are in lower case. */
public class CalendarWords(public val months: Map<String, Int>, public val weekdays: Map<String, Int>)
