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
    /** What [number] draws in this [language]. */
    suspend fun draw(language: String, number: Int): List<Example>
}

/** Reads the examples from the files in `raw`, one for each language, and keeps the last ones that it has drawn. */
internal class ExampleFiles(
    private val context: Context,
    /** There are rates for the currencies of all countries, so the examples do not wait until the rates are read. */
    private val currencyOfHome: (Locale) -> String? = ::currencyOf,
) : ExampleSource {
    @Volatile
    private var last: Pair<Draw, List<Example>>? = null

    /** An example is a query, so its [language] is one of the queries, whatever language the app is shown in. */
    override suspend fun draw(language: String, number: Int): List<Example> {
        val draw = Draw(
            number,
            language,
            locales = context.resources.configuration.locales,
            format = Locale.getDefault(Locale.Category.FORMAT),
            home = systemLocale(context),
        )
        return last?.takeIf { it.first == draw }?.second
            ?: withContext(Dispatchers.IO) { read(draw) }.also { last = draw to it }
    }

    /** All that the examples depend on. */
    private data class Draw(
        val number: Int,
        val language: String,
        val locales: LocaleList,
        val format: Locale,
        val home: Locale,
    )

    private fun read(draw: Draw): List<Example> {
        val resources = resourcesIn(draw.language, draw.locales)
        return ExamplePool(
            resources.linesOf(R.raw.shared_examples),
            resources.linesOf(R.raw.examples),
            symbolsOf(draw.format).decimalSeparator,
        ).draw(draw.number, currencyOfHome(draw.home))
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
