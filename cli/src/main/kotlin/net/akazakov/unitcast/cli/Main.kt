package net.akazakov.unitcast.cli

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.rates.RatesStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.system.exitProcess

private const val USAGE = "usage: [--at=<instant>] [--zone=<id>] [--count=<n>] [--refresh] <query>"

/** Tries the engine without the app. This module is a tool for developers and is not shipped. */
public fun main(args: Array<String>) {
    exitProcess(run(args.toList(), ::println))
}

/** Answers one query with [print] and returns the exit code: 0 for an answer, 1 for an error. */
internal fun run(args: List<String>, print: (String) -> Unit): Int {
    val (options, words) = args.partition { it.startsWith("--") }
    val text = words.joinToString(" ")
    if (text.isBlank()) {
        print(USAGE)
        return 1
    }
    val rates = RatesStore(File.createTempFile("unitcast", ".json").apply { deleteOnExit() })
    if ("--refresh" in options) print("rates   ${rates.refresh(LocalDate.now(ZoneOffset.UTC))}")
    val request = Request(
        text = text,
        locale = enUs,
        now = options.valueOf("--at")?.let(Instant::parse) ?: Instant.now(),
        zone = options.valueOf("--zone")?.let(ZoneId::of) ?: ZoneId.systemDefault(),
        rates = rates.current(),
        options = Options(answers = options.valueOf("--count")?.toInt() ?: 5),
    )
    val response = Engine().answer(request)
    lines(response, request).forEach(print)
    return if (response is Response.Answered) 0 else 1
}

private fun List<String>.valueOf(option: String): String? = find { it.startsWith("$option=") }?.substringAfter('=')

private fun lines(response: Response, request: Request): List<String> = when (response) {
    is Response.Answered ->
        listOf("parsed  ${response.parsed.text}") + readings(response.alternatives, request.text) +
            "answer  ${response.answers.first()}" + response.answers.drop(1).map { "        $it" } +
            if (response.usesRates) listOf("rates   ${request.rates.date}") else emptyList()

    is Response.NotUnderstood ->
        listOf("error   ${response.error.reason}") + marked(request.text, response.error.span)

    is Response.NotComputable ->
        listOf("parsed  ${response.parsed.text}") + readings(response.alternatives, request.text) +
            "error   ${response.error.reason}" + marked(request.text, response.error.span)
}

private fun readings(words: List<AmbiguousWord>, text: String): List<String> = words.map { word ->
    val options = word.options.joinToString { if (it == word.selected) "[${nameOf(it)}]" else nameOf(it) }
    "reading ${text.substring(word.span.start, word.span.end)}: $options"
}

private fun nameOf(reading: Reading): String = when (reading) {
    is ZoneReading -> reading.name

    is UnitReading -> reading.factors.joinToString(" × ") { (unit, exponent) ->
        if (exponent == 1) unit.many else "${unit.many}^$exponent"
    }
}

/** The query with carets below the place of an error. */
private fun marked(text: String, span: Span): List<String> =
    listOf("        $text", "        " + " ".repeat(span.start) + "^".repeat(maxOf(1, span.end - span.start)))
