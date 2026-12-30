package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.UnitReading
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
)

/** Forces the word at [span] to have the meaning [reading]. */
public class ReadingChoice(public val span: Span, public val reading: UnitReading)

/** How numbers and dates are written where the user lives. */
public class LocaleData(
    /** Region code that a spelling of the catalog may ask for. */
    public val region: String,
    public val decimalSeparator: Char,
    /** Separates groups of three digits, or `null` if digits are never grouped. */
    public val groupSeparator: Char?,
    public val dateOrder: DateOrder,
)

/** The order of the numbers in a date such as `1/2/2027`. */
public enum class DateOrder { MonthFirst, DayFirst, YearFirst }
