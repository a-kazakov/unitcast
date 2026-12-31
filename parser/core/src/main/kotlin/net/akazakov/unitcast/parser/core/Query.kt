package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.Reading
import java.time.Instant
import java.time.ZoneId

/** Everything that the meaning of a [text] depends on. Equal queries have equal meanings. */
public class Query(
    public val text: String,
    public val locale: LocaleData,
    /** The current moment. The parser ignores the fraction of its second. */
    public val now: Instant,
    /** The time zone of the user. */
    public val zone: ZoneId,
    /** Readings that the user has picked. A choice that does not fit the text is ignored. */
    public val choices: List<ReadingChoice> = emptyList(),
    /**
     * Readings that the user prefers, best first. Of the readings of an ambiguous word that fit the query, these go
     * before the others, which keep the order of the catalog. A spelling in the exact case still comes before one in
     * another case, one from the region before those from others, and the full name of a unit always means it.
     */
    public val preferred: List<Reading> = emptyList(),
    /**
     * Readings that this text had earlier. A word prefers them to those of [preferred]. The unit of an angle that the
     * text leaves open stays the one of its place.
     */
    public val seen: List<ReadingChoice> = emptyList(),
)

/** Forces the word at [span] to have the meaning [reading]. */
public class ReadingChoice(public val span: Span, public val reading: Reading)

/** How numbers and dates are written where the user lives. */
public class LocaleData(
    /** Region code that a spelling of the catalog may ask for. */
    public val region: String,
    public val decimalSeparator: Char,
    /** Separates groups of three digits, or `null` if digits are never grouped. */
    public val groupSeparator: Char?,
    public val dateOrder: DateOrder,
    /** Whether the user's clock is a 24-hour one. It decides how times are printed, and never how they are read. */
    public val is24Hour: Boolean = false,
    /** Whether the digits before the last group are also grouped in pairs, as in South Asia: `1,00,000`. */
    public val hasPairs: Boolean = false,
)

/** The order of the numbers in a date such as `1/2/2027`. */
public enum class DateOrder { MonthFirst, DayFirst, YearFirst }
