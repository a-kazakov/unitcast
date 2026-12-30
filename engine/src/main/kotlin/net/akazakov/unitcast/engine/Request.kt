package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.units.ExchangeRates
import java.time.Instant
import java.time.ZoneId

/** Everything that an answer depends on. Equal requests get equal responses. */
public class Request(
    public val text: String,
    public val locale: LocaleData,
    /** The current moment. */
    public val now: Instant,
    /** The time zone of the user. */
    public val zone: ZoneId,
    public val rates: ExchangeRates,
    public val options: Options,
)

/** What the user sees and prefers. */
public class Options(
    /** The largest number of answers that is useful, the main one included. */
    public val answers: Int,
    /** Readings of ambiguous words that the user has picked for this text. */
    public val choices: List<ReadingChoice> = emptyList(),
    /**
     * Keys of the units that the user uses, and how much; every score is above zero. The highest come first among the
     * answers and among the readings of an ambiguous word. The key of a set of units is in [Response.Answered.units]
     * after the user has asked for it, and that of a place after the user has picked it. Unknown ones are ignored.
     */
    public val favourites: Map<String, Double> = emptyMap(),
    /** Readings that this text showed the user earlier, at their places. Those that fit come before the favourites. */
    public val readings: List<ReadingChoice> = emptyList(),
) {
    init {
        require(answers >= 1) { "the main answer is always there" }
    }
}
