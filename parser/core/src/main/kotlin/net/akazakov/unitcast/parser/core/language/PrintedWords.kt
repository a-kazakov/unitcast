package net.akazakov.unitcast.parser.core.language

/** The words that the parsed line uses. The parser has to understand each of them. */
public class PrintedWords(
    /** Twelve names in the order of the year. */
    public val months: List<String>,
    public val beforeNoon: String,
    public val afterNoon: String,
    public val percent: String,
    /** Follows the number of seconds after the Unix epoch. */
    public val timestamp: String,
    /** Stands before the radix of a number base. */
    public val numberBase: String,
)
