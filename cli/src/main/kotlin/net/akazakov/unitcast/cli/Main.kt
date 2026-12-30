package net.akazakov.unitcast.cli

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.WordChoice
import net.akazakov.unitcast.engine.supportedLanguages
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.rates.RatesStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.system.exitProcess

private const val USAGE =
    "usage: [--lang=<codes>] [--shown=<code>] [--at=<instant>] [--zone=<id>] [--count=<n>] [--refresh] <query>\n" +
        "A query `-` reads one query from each line of the input and answers each of them in one line."

private const val EVERY_LINE = "-"

/** Tries the engine without the app. This module is a tool for developers and is not shipped. */
public fun main(args: Array<String>) {
    exitProcess(run(args.toList(), ::println))
}

/** Answers one query with [print] and returns the exit code: 0 for an answer, 1 for an error. */
internal fun run(args: List<String>, print: (String) -> Unit): Int {
    val (options, words) = args.partition { it.startsWith("--") }
    val text = words.joinToString(" ")
    return if (text.isBlank()) {
        print(USAGE)
        1
    } else {
        answer(text, options, print)
    }
}

private fun answer(text: String, options: List<String>, print: (String) -> Unit): Int {
    val rates = RatesStore(File.createTempFile("unitcast", ".json").apply { deleteOnExit() })
    if ("--refresh" in options) print("rates   ${rates.refresh(LocalDate.now(ZoneOffset.UTC))}")
    val languages = options.valueOf("--lang")?.split(",") ?: supportedLanguages().take(1)
    val engine = Engine(languages, options.valueOf("--shown"))
    fun requestOf(text: String) = Request(
        text = text,
        locale = localeOf(languages.first()),
        now = options.valueOf("--at")?.let(Instant::parse) ?: Instant.now(),
        zone = options.valueOf("--zone")?.let(ZoneId::of) ?: ZoneId.systemDefault(),
        rates = rates.current(),
        options = Options(answers = options.valueOf("--count")?.toInt() ?: 5),
    )
    return if (text == EVERY_LINE) {
        generateSequence(::readlnOrNull).forEach { print(summary(it, engine.answer(requestOf(it)))) }
        0
    } else {
        val response = engine.answer(requestOf(text))
        lines(response, requestOf(text)).forEach(print)
        if (response is Response.Answered) 0 else 1
    }
}

private fun summary(query: String, response: Response): String = when (response) {
    is Response.Answered -> "$query | ${response.parsed.text} | ${response.answers.joinToString(" ; ")}"
    is Response.NotUnderstood -> "$query | ${response.error.reason} at ${response.error.span.start}"
    is Response.NotComputable -> "$query | ${response.parsed.text} | ${response.error.reason}"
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

private fun readings(words: List<WordChoice>, text: String): List<String> = words.map { word ->
    val options = word.options.joinToString { if (it.reading == word.selected) "[${it.name}]" else it.name }
    "reading ${text.substring(word.span.start, word.span.end)}: $options"
}

/** The query with carets below the place of an error. */
private fun marked(text: String, span: Span): List<String> =
    listOf("        $text", "        " + " ".repeat(span.start) + "^".repeat(maxOf(1, span.end - span.start)))
