package net.akazakov.unitcast.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.currencyOf
import net.akazakov.unitcast.calculation.symbolsOf
import java.util.Locale

/** Where the examples for an empty field come from. */
fun interface ExampleSource {
    /** What [number] draws for a user with these active [languages], in the first of them. */
    suspend fun draw(languages: List<String>, number: Int): List<Example>
}

/** Reads the examples from the files in `raw`, one for each language, and keeps the last ones that it has drawn. */
internal class ExampleFiles(
    private val context: Context,
    /** Writes queries with the symbols of units that the first of the languages has of its own. */
    private val inOwnSymbols: suspend (languages: List<String>, queries: List<String>) -> List<String>,
    /** There are rates for the currencies of all countries, so the examples do not wait until the rates are read. */
    private val currencyOfHome: (Locale) -> String? = ::currencyOf,
) : ExampleSource {
    @Volatile
    private var last: Pair<Draw, List<Example>>? = null

    /** An example is a query, so its language is one of the queries, whatever language the app is shown in. */
    override suspend fun draw(languages: List<String>, number: Int): List<Example> {
        val draw = Draw(
            number,
            languages,
            locales = context.resources.configuration.locales,
            format = Locale.getDefault(Locale.Category.FORMAT),
            home = systemLocale(context),
        )
        return last?.takeIf { it.first == draw }?.second
            ?: withContext(Dispatchers.IO) { read(draw) }.also { last = draw to it }
    }

    private suspend fun inOwnSymbols(examples: List<Example>, languages: List<String>): List<Example> {
        val (shared, worded) = examples.partition { it.isShared }
        if (shared.isEmpty()) return worded
        val queries = inOwnSymbols(languages, shared.map { it.query })
        val own = shared.zip(queries) { example, query -> example to example.copy(query = query) }.toMap()
        // A small screen shows only the first ones, so the order matters.
        return examples.map { own[it] ?: it }
    }

    /** All that the examples depend on. */
    private data class Draw(
        val number: Int,
        val languages: List<String>,
        val locales: LocaleList,
        val format: Locale,
        val home: Locale,
    )

    private suspend fun read(draw: Draw): List<Example> {
        val resources = resourcesIn(draw.languages.first(), draw.locales)
        return ExamplePool(
            resources.linesOf(R.raw.shared_examples),
            resources.linesOf(R.raw.examples),
            symbolsOf(draw.format).decimalSeparator,
        ).draw(draw.number, currencyOfHome(draw.home)) { inOwnSymbols(it, draw.languages) }
    }

    /** Chinese and Serbian have two scripts. A [language] does not say which, but the [locales] of the user do. */
    private fun resourcesIn(language: String, locales: LocaleList): Resources =
        (0 until locales.size()).asSequence().map { resourcesIn(locales[it]) }
            .find { it.getString(R.string.language) == language }
            ?: resourcesIn(Locale.forLanguageTag(language))

    private fun resourcesIn(locale: Locale): Resources {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        return context.createConfigurationContext(configuration).resources
    }

    private fun Resources.linesOf(file: Int) = openRawResource(file).bufferedReader().use { it.readLines() }
}
