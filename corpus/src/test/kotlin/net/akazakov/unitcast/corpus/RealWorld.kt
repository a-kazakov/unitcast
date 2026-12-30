package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.rules.contextRules
import java.time.Instant
import java.time.ZoneId

/** The parser with all rules, English and real units, at the moment and place that the corpus assumes. */
internal object RealWorld {
    private val catalog = TestCatalog(readResource("units.txt").lines(), readCurrencyCodes()).catalog
    private val parser = QueryParser(catalog, EnglishLanguage, contextRules)
    private val printer = ParsedLinePrinter(EnglishLanguage)

    fun parse(text: String, zone: ZoneId = ZoneId.of("America/Los_Angeles")): ParseResult =
        parser.parse(Query(text, enUs, Instant.parse("2026-12-30T05:36:00Z"), zone))

    fun print(tree: Node): String = printer.print(tree, enUs).text
}
