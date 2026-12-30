package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.AngleUnits
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.tree.Node
import org.junit.jupiter.api.Assertions.assertEquals
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset

internal val span: Span = Span(0, 1)
internal val stretch: Dimension = Dimension.of(BaseDimension("stretch"))
internal val lapse: Dimension = Dimension.of(BaseDimension("lapse"))
internal val blip: CatalogUnit = CatalogUnit("blip", "blip", "blips", stretch, sizeRank = 1)
internal val zork: CatalogUnit = CatalogUnit("zork", "zork", "zorks", lapse, sizeRank = 1)
internal val whirl: CatalogUnit = CatalogUnit("whirl", "whirl", "whirls", Dimension.None, sizeRank = 1)
internal val twirl: CatalogUnit = CatalogUnit("twirl", "twirl", "twirls", Dimension.None, sizeRank = 0)

/** Two units, one function name of two tokens and no context rule: what the core can do alone. */
internal object TinyWorld {
    val catalog: UnitCatalog = UnitCatalog(
        spellings = listOf(blip, zork, whirl, twirl)
            .flatMap { unit -> listOf(unit.one, unit.many).map { UnitSpelling(it, UnitReading(unit)) } } +
            listOf(
                UnitSpelling("¤", UnitReading(blip), writtenBefore = true),
                UnitSpelling("Bl.", UnitReading(blip), writtenBefore = true),
                UnitSpelling("BLP", UnitReading(blip)),
                UnitSpelling("BLP", UnitReading(blip), writtenBefore = true, writtenAfter = false),
                UnitSpelling("Z/", UnitReading(zork), caseSensitive = true, writtenBefore = true, writtenAfter = false),
                UnitSpelling("z", UnitReading(blip)),
                UnitSpelling("M", UnitReading(zork), caseSensitive = true),
                UnitSpelling("tick", UnitReading(zork)),
                UnitSpelling("tick", UnitReading(twirl), isPart = true),
                UnitSpelling("heap of blips", UnitReading(UnitReading(blip).factors, count = BigDecimal(20))),
            ),
        clock = zork,
        angles = AngleUnits(listOf(whirl, twirl), circular = whirl),
    )
    val locale: LocaleData = LocaleData("XX", decimalSeparator = '.', groupSeparator = ',', DateOrder.MonthFirst)

    /** Writes a comma in numbers and separates arguments with a semicolon. */
    val commaLocale: LocaleData = LocaleData("YY", decimalSeparator = ',', groupSeparator = '.', DateOrder.DayFirst)
    private val parser = parserWith(emptyList())
    private val printer = ParsedLinePrinter(TinyLanguage())

    fun parserWith(rules: List<ContextRule>, language: TinyLanguage = TinyLanguage()): QueryParser =
        QueryParser(catalog, language, rules)

    fun query(text: String, locale: LocaleData = TinyWorld.locale): Query =
        Query(text, locale, Instant.EPOCH, ZoneOffset.UTC)

    fun treeOf(text: String, locale: LocaleData = TinyWorld.locale): Node =
        when (val result = parser.parse(query(text, locale))) {
            is ParseResult.Success -> result.tree
            is ParseResult.Failure -> throw AssertionError("`$text` is ${result.error}")
        }

    fun print(tree: Node, locale: LocaleData = TinyWorld.locale): String = printer.print(tree, locale).text

    /** The parsed line, or the reason for the failure and the text that it blames. */
    fun read(text: String, locale: LocaleData = TinyWorld.locale): String =
        when (val result = parser.parse(query(text, locale))) {
            is ParseResult.Success -> print(result.tree, locale)
            is ParseResult.Failure -> with(result.error) { "$reason: ${text.substring(span.start, span.end)}" }
        }

    fun assertMeanings(vararg expected: Pair<String, String>, locale: LocaleData = TinyWorld.locale) {
        assertEquals(readable(expected.toList()), readable(expected.map { (text) -> text to read(text, locale) }))
    }

    private fun readable(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("\n") { (text, meaning) -> "`$text` is `$meaning`" }
}
