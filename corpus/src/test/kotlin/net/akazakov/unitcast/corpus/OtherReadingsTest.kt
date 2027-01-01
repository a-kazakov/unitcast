package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/**
 * The parser finds out what else a word can mean by reading the query again, and then it only repeats what depends on
 * this word. The result has to be the same as that of a query that is read from the beginning with this choice.
 */
class OtherReadingsTest {
    @Test
    fun `queries of the corpus`() {
        val queries = readCorpus().map { it.query }
        val failures = listOf(listOf("en"), listOf("de", "en"), listOf("es", "ar"), listOf("ko", "ja", "en"))
            .flatMap { codes -> Reader(codes).failures(queries) }
        assertEquals(emptyList<String>(), failures)
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `queries of each language`(code: String) {
        val queries = readResource("languages/$code.txt").lines().filter { " | " in it && !it.startsWith("#") }
            .map { it.substringBefore(" | ") }
        assertEquals(emptyList<String>(), Reader(listOf(code, "en")).failures(queries))
    }

    @Test
    fun `long queries`() {
        val parts = listOf("8 oz", "1 min", "5 in", "3 m per min", "10% of 5 oz", "9:00 - 1 min", "max(1 min, 2 oz)")
        val queries = parts.flatMap { part ->
            listOf(" + ", " - ", " * ", " / ", " ").map { sign -> List(LENGTH) { part }.joinToString(sign) }
        }
        val reader = Reader(listOf("en", "es", "de"))
        assertEquals(emptyList<String>(), reader.failures(queries + queries.map { "$it in oz" }))
        assertTrue(reader.choicesOf(queries.first()).size > LENGTH)
    }

    private class Reader(codes: List<String>) {
        private val words = LanguageSet(codes, shown = codes.first())
        private val parser = QueryParser(
            UnitCatalog(words.spellings, UnitData.clock, UnitData.angles),
            words,
            contextRules,
        )
        private val name = codes.joinToString()

        fun failures(queries: List<String>): List<String> = queries.flatMap { query ->
            val result = read(query) as? ParseResult.Success
            choicesOf(query).filter { !result?.treeWith(it).isSameAs(treeOf(query, it)) }
                .map { choice -> "$name: $query with ${choice.map { "${it.span} ${it.reading}" }}" }
        }

        /** Each other meaning of each word, and of the first and the last one together. */
        fun choicesOf(query: String): List<List<ReadingChoice>> {
            val words = (read(query) as? ParseResult.Success)?.ambiguousWords.orEmpty()
            val others = words.map { word ->
                word.options.filter { it != word.selected }.map { ReadingChoice(word.span, it) }
            }
            val both = if (others.size < 2) emptyList() else listOf(listOf(others.first().last(), others.last().last()))
            return others.flatten().map(::listOf) + both
        }

        private fun Node?.isSameAs(other: Node?): Boolean =
            if (this == null || other == null) this === other else hasSameMeaningAs(other)

        private fun treeOf(query: String, choices: List<ReadingChoice>): Node? =
            (read(query, choices) as? ParseResult.Success)?.tree

        private fun read(query: String, choices: List<ReadingChoice> = emptyList()) =
            parser.parse(Query(query, enUs, corpusNow, corpusZone, choices))
    }

    private companion object {
        const val LENGTH = 12

        @JvmStatic
        fun languages(): List<String> = languageCodes - "en"
    }
}
