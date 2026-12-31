package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Node
import org.junit.jupiter.api.Assertions.assertEquals
import java.time.Instant

/** Every rule with a made-up catalog and language. At home it is 2026-12-29, 21:36, the second day of a week. */
internal object InventedWorld {
    val locale: LocaleData = LocaleData("XX", decimalSeparator = '.', groupSeparator = ',', DateOrder.MonthFirst)
    private val parser = QueryParser(inventedCatalog, InventedLanguage, contextRules)
    private val printer = ParsedLinePrinter(InventedLanguage)

    /** The user has used the last of the [preferred] readings three times, the one before it six times, and so on. */
    fun parse(
        text: String,
        locale: LocaleData = InventedWorld.locale,
        choices: List<ReadingChoice> = emptyList(),
        preferred: List<Reading> = emptyList(),
    ): ParseResult {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val scores = preferred.reversed().withIndex().associate { (index, reading) -> reading to 3.0 * (index + 1) }
        return parser.parse(Query(text, locale, now, InventedZones.home, choices, scores))
    }

    fun treeOf(text: String, locale: LocaleData = InventedWorld.locale): Node =
        when (val result = parse(text, locale)) {
            is ParseResult.Success -> result.tree
            is ParseResult.Failure -> throw AssertionError("`$text` is ${result.error}")
        }

    fun print(tree: Node, locale: LocaleData = InventedWorld.locale): String = printer.print(tree, locale).text

    fun lineOf(text: String): ParsedLine = printer.print(treeOf(text), locale)

    /** The parsed line, or the reason for the failure and the text that it blames. */
    fun read(text: String, locale: LocaleData = InventedWorld.locale): String =
        when (val result = parse(text, locale)) {
            is ParseResult.Success -> print(result.tree, locale)
            is ParseResult.Failure -> with(result.error) { "$reason: ${text.substring(span.start, span.end)}" }
        }

    /** Checks what queries mean; the second of each pair is a parsed line. */
    fun assertMeanings(vararg expected: Pair<String, String>) {
        assertEquals(readable(expected.toList()), readable(expected.map { (text) -> text to read(text) }))
    }

    /** Checks the reason for failures and, after a colon, the text that they blame. */
    fun assertFailures(reason: Reason, vararg expected: Pair<String, String>) {
        assertMeanings(*expected.map { (text, blamed) -> text to "$reason: $blamed" }.toTypedArray())
    }

    private fun readable(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("\n") { (text, meaning) -> "`$text` is `$meaning`" }
}
