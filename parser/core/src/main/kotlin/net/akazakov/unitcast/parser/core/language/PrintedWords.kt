package net.akazakov.unitcast.parser.core.language

/** The words that the parsed line and the answers use. The parser has to understand each of them. */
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
    /** The distance to a day or a moment that is still to come, with `%s` for the duration. */
    public val ahead: String,
    /** The same for one that has passed. */
    public val passed: String,
    /** The current day. */
    public val today: String,
)
