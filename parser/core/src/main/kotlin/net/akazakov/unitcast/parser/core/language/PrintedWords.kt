package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.Notation
import java.time.LocalDate

/** The words that the parsed line uses. The parser has to understand each of them. */
public class PrintedWords(
    /** A date in full. */
    public val date: (LocalDate) -> String,
    /** The digits of a clock with twelve hours together with the half of the day. */
    public val time: (digits: String, isBeforeNoon: Boolean) -> String,
    /** The text of a date together with the text of a time. */
    public val moment: (date: String, time: String) -> String,
    public val percent: String,
    /** Follows the number of seconds after the Unix epoch. */
    public val timestamp: String,
    /** Stands before the radix of a number base. */
    public val numberBase: String,
    /** Asks for the day of a moment. */
    public val day: String,
    public val notation: (Notation) -> String,
)
