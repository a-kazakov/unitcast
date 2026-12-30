package net.akazakov.unitcast.ui

import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.print.Segment
import net.akazakov.unitcast.units.UnitData
import java.time.LocalDate

internal fun quantity(number: String, unit: String, key: String? = unit) =
    ShownAnswer(ShownAnswer.Kind.Quantity, number, unit, key)

internal val weight = UnitReading(UnitData.unit("ounce"))
internal val volume = UnitReading(UnitData.unit("fluid-ounce"))

/** `8 oz`, a weight that could be a volume. */
internal val ounces = Result(
    text = "8 oz",
    parsed = ParsedLine("8 ounces", listOf(Segment(Span(0, 1), Span(0, 1)), Segment(Span(2, 8), Span(2, 4)))),
    words = listOf(AmbiguousWord(Span(2, 4), weight, listOf(weight, volume))),
    answers = listOf(
        quantity("226.8", "g"), quantity("0.5", "lb"), quantity("0.23", "kg"), quantity("7.29", "troy oz"),
        quantity("3,500", "gr"), quantity("226,796.19", "mg"), quantity("1,133.98", "ct"), quantity("0.04", "st"),
        quantity("0.0002", "t"), quantity("0.0003", "short tons"), quantity("0.0155", "slugs"),
    ),
    ratesDate = null,
)

internal val francs = Result(
    text = "100 swiss francs",
    parsed = ParsedLine("100 CHF", emptyList()),
    words = emptyList(),
    answers = listOf(
        quantity("115.48", "USD"),
        quantity("108.27", "EUR"),
        quantity("17,984.11", "JPY"),
        quantity("92.10", "GBP"),
        quantity("843.02", "CNY"),
        quantity("157.90", "CAD"),
        quantity("172.31", "AUD"),
    ),
    ratesDate = LocalDate.of(2026, 12, 29),
)

internal const val LONG_LINE =
    "(January 8, 2027, 2:15 am UTC − December 29, 2026, 9:36 pm Pacific) " +
        "× (14 USD/hour + 2 EUR/day)"

internal val long = Result(
    text = "(next Friday at 2:15 UTC - now) at (14 USD/h + 2 EUR/day)",
    parsed = ParsedLine(LONG_LINE, emptyList()),
    words = emptyList(),
    answers = listOf(quantity("2,996.00", "USD")) + francs.answers.drop(1),
    ratesDate = LocalDate.of(2026, 12, 29),
)

internal val moment = Result(
    text = "3 pm in Tokyo",
    parsed = ParsedLine("December 30, 2026, 3:00 pm Pacific → Tokyo", emptyList()),
    words = emptyList(),
    answers = listOf(
        ShownAnswer(ShownAnswer.Kind.LocalTime, "Wednesday, December 30, 2026, 11:45 pm Pacific", "", null),
        ShownAnswer(ShownAnswer.Kind.LocalTime, "December 31, 2026, 7:45 am UTC", "", null),
        ShownAnswer(ShownAnswer.Kind.FromNow, "+3", "h", null),
        ShownAnswer(ShownAnswer.Kind.Unix, "1798703100", "", null),
    ),
    ratesDate = null,
)

internal val earlier = listOf(
    HistoryEntry("240 miles at 60 mph", "4 h"),
    HistoryEntry("20% off 80", "64"),
    HistoryEntry("5 in in cm", "12.7 cm"),
    HistoryEntry("350 F in C", "176.67 °C"),
    HistoryEntry("6 ft 2 in", "187.96 cm"),
    HistoryEntry("100 swiss francs", "115.48 USD"),
)
