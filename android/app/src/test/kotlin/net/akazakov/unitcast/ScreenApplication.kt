package net.akazakov.unitcast

import android.text.format.DateFormat
import kotlinx.coroutines.flow.first
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeUsage
import net.akazakov.unitcast.data.systemLocale
import net.akazakov.unitcast.model.FakeModel
import net.akazakov.unitcast.ui.calculated
import net.akazakov.unitcast.ui.usesOf
import java.io.File

internal fun supportedLanguages() = File(System.getProperty("unitcast.languages"), "languages.txt")
    .readText().trim().lines().map { it.substringBefore(' ') }

/** Keep the activity, DataStore and locale changes real. Only the calculator and downloads are fakes. */
class ScreenApplication : UnitcastApplication() {
    override fun createServices() = Services(
        this,
        FakeRates(),
        languageOf = { tag -> tag.substringBefore('-').takeIf { it in supportedLanguages() } },
        supported = ::supportedLanguages,
        usage = FakeUsage,
        examples = { _, _ -> listOf(Example(1, "2 m in ft")) },
        model = FakeModel(),
    ) { languages, data ->
        Calculator { text, picks ->
            val shown = getString(R.string.language)
            when {
                text.endsWith("Meilen in km") ->
                    calculated(text, language = shown, languages = listOf("de"))

                text == "5 キロ" -> calculated(text, languages = languages.active.first())

                text == "100 eur" -> calculated(text, region = systemLocale(this).country)

                text == "6 pm UTC in UTC" -> calculated(text, is24Hour = DateFormat.is24HourFormat(this))

                text == "50" || (text.isBlank() && "INR" in data.favourites.first()) ->
                    calculated(text, favourites = usesOf("INR", "USD"))

                else -> calculated(text, picks)
            }
        }
    }
}
