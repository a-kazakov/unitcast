package net.akazakov.unitcast.parser.core

/** Why a query has no meaning, and the part of its text that is to blame. */
public data class ParseError(val reason: Reason, val span: Span)

/** What is wrong with a query. The caller chooses the words that explain it. */
public enum class Reason {
    /** A word that is neither in the language pack nor in the catalog. */
    UnknownWord,

    /** A number, a date or a time of day that cannot exist, or digits that are grouped wrongly. */
    InvalidNumber,

    /** Two values stand next to each other and nothing says how to combine them. */
    MissingOperator,

    /** The text ends where a value, a target or a closing parenthesis has to follow. */
    Incomplete,

    /** The words are known, but not in this order. */
    Syntax,

    /** The dimensions of the operands do not allow the operation. */
    IncompatibleUnits,

    /** The value before a rate matches both sides of the rate. */
    AmbiguousRate,

    /** The query is longer, deeper or more ambiguous than the parser accepts. */
    TooComplex,
}
