package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.withAverages
import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.UnitReading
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

/** The user of the corpus with a clock that counts to 24. */
internal val with24Hours: LocaleData =
    with(enUs) { LocaleData(region, decimalSeparator, groupSeparator, dateOrder, is24Hour = true) }
internal val corpusRates: ExchangeRates = checkNotNull(exchangeRatesFrom(readResource("rates-usd.json")))

/** The parser with all rules, English and real units, and the evaluator, where and when the corpus is. */
internal object RealWorld {
    private val parser = QueryParser(UnitData.catalog, EnglishLanguage, contextRules)
    private val printer = ParsedLinePrinter(EnglishLanguage)

    private val evaluator = Evaluator(corpusRates, EnglishLanguage.zones.nameOf(corpusZone))

    fun parse(text: String, zone: ZoneId = corpusZone, preferred: List<UnitReading> = emptyList()): ParseResult =
        parser.parse(Query(text, enUs, corpusNow, zone, preferred = preferred))

    fun evaluate(tree: Node): Evaluation = evaluator.evaluate(tree)

    /** The line as the engine shows it, see [withAverages]. */
    fun print(tree: Node, locale: LocaleData = enUs): String = printer.print(evaluator.withAverages(tree), locale).text

    /** Whether both trees have the same meaning, if every month and year has its average length. */
    fun areSame(one: Node, other: Node): Boolean = evaluator.withAverages(one).hasSameMeaningAs(
        evaluator.withAverages(other),
    )
}
