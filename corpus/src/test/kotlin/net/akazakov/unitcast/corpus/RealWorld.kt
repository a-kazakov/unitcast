package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.withLengths
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.rates.exchangeRatesFrom
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import java.time.Instant
import java.time.ZoneId

/** The moment, the place and the exchange rates that the corpus assumes. */
internal val corpusNow: Instant = Instant.parse("2026-12-30T05:36:00Z")
internal val corpusZone: ZoneId = ZoneId.of("America/Los_Angeles")

/** How numbers and dates are written in the United States. */
internal val enUs: LocaleData = localeOf("en")
internal val english: LanguageSet = LanguageSet(listOf("en"), shown = "en")

/** The user of the corpus with a 24-hour clock. */
internal val with24Hours: LocaleData =
    with(enUs) { LocaleData(region, decimalSeparator, groupSeparator, dateOrder, is24Hour = true) }
internal val corpusRates: ExchangeRates = checkNotNull(exchangeRatesFrom(readResource("rates-usd.json")))

/** The parser with all rules, English and real units, and the evaluator, at the corpus's place and time. */
internal object RealWorld {
    private val parser = QueryParser(
        UnitCatalog(english.spellings, UnitData.clock, UnitData.angles),
        english,
        contextRules,
    )
    private val printer = ParsedLinePrinter(english)

    private val evaluator = Evaluator(corpusRates, english.zones.nameOf(corpusZone))

    /**
     * Each of the [preferred] readings has been used this number of [times]; the [local] ones are common where the user
     * is.
     */
    fun parse(
        text: String,
        zone: ZoneId = corpusZone,
        preferred: List<Reading> = emptyList(),
        times: Double = 1.0,
        choices: List<ReadingChoice> = emptyList(),
        local: Set<Reading> = emptySet(),
    ): ParseResult {
        val scores = preferred.associateWith { times }
        return parser.parse(Query(text, enUs, corpusNow, zone, choices, scores, local = local))
    }

    fun evaluate(tree: Node): Evaluation = evaluator.evaluate(tree)

    /** The line as the engine shows it, see [withLengths]. */
    fun print(tree: Node, locale: LocaleData = enUs): String = printer.print(evaluator.withLengths(tree), locale).text

    /** The name of a unit without a number, as in the parsed line. */
    fun nameOf(unit: CatalogUnit): String = english.units.nameOf(unit, UnitPlace.Alone)

    /** Whether both trees have the same meaning, if the length of every month and year is written out. */
    fun areSame(one: Node, other: Node): Boolean = evaluator.withLengths(one).hasSameMeaningAs(
        evaluator.withLengths(other),
    )
}
