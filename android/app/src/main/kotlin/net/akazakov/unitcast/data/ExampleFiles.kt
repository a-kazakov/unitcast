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
    /** What [number] draws for a user with these [active] languages; `null` while they are not known. */
    suspend fun draw(active: List<String>?, number: Int): List<Example>
}

/** Reads the examples from the files in `raw`, one for each language, and keeps the last ones that it has drawn. */
internal class ExampleFiles(
    private val context: Context,
    /** There are rates for the currencies of all countries, so the examples do not wait until the rates are read. */
    private val currencyOfHome: (Locale) -> String? = ::currencyOf,
) : ExampleSource {
    @Volatile
    private var last: Pair<Draw, List<Example>>? = null

    /**
     * The examples are in the language of the app if it is active, and otherwise in the first active one, because a
     * query understands no other language. Usually the same ones are drawn before and after the languages are known,
     * and
     * then the second read takes no time.
     */
    override suspend fun draw(active: List<String>?, number: Int): List<Example> {
        val shown = context.getString(R.string.language)
        val draw = Draw(
            number,
            otherLanguage = active?.takeIf { shown !in it }?.first(),
            shownIn = context.resources.configuration.locales,
            format = Locale.getDefault(Locale.Category.FORMAT),
            home = systemLocale(context),
        )
        return last?.takeIf { it.first == draw }?.second
            ?: withContext(Dispatchers.IO) { read(draw) }.also { last = draw to it }
    }

    /** All that the examples depend on. */
    private data class Draw(
        val number: Int,
        val otherLanguage: String?,
        val shownIn: LocaleList,
        val format: Locale,
        val home: Locale,
    )

    private fun read(draw: Draw): List<Example> {
        val resources = draw.otherLanguage?.let(::resourcesIn) ?: context.resources
        return ExamplePool(
            resources.linesOf(R.raw.shared_examples),
            resources.linesOf(R.raw.examples),
            symbolsOf(draw.format).decimalSeparator,
        ).draw(draw.number, currencyOfHome(draw.home))
    }

    private fun resourcesIn(language: String): Resources {
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(language))
        return context.createConfigurationContext(configuration).resources
    }

    private fun Resources.linesOf(file: Int) = openRawResource(file).bufferedReader().use { it.readLines() }
}
