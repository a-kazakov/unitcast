package net.akazakov.unitcast.ui

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.icu.text.StringSearch
import java.text.StringCharacterIterator
import java.util.Locale

/** A language with its name in itself and in the language of the user. */
internal class NamedLanguage(val code: String, val ownName: String, val name: String)

/** In the order of the names that the user can read. */
internal fun named(languages: List<String>, locale: Locale): List<NamedLanguage> =
    languages.map { NamedLanguage(it, ownNameOf(it), nameOf(it, locale)) }
        .sortedWith(compareBy(Collator.getInstance(locale)) { it.name })

/** Those of the [languages] with a name that contains the [text], in any case and with or without accents. */
internal fun found(languages: List<NamedLanguage>, text: String, locale: Locale): List<NamedLanguage> {
    val pattern = text.trim()
    if (pattern.isEmpty()) return languages
    val collator = (Collator.getInstance(locale) as RuleBasedCollator).apply { strength = Collator.PRIMARY }
    fun matches(name: String) =
        StringSearch(pattern, StringCharacterIterator(name), collator).first() != StringSearch.DONE
    return languages.filter { matches(it.ownName) || matches(it.name) }
}

/** The name of a [language] in this language itself, such as `Español`. */
internal fun ownNameOf(language: String): String = nameOf(language, Locale.forLanguageTag(language))

/** The name of a [language] for a reader of [locale]. */
internal fun nameOf(language: String, locale: Locale): String =
    Locale.forLanguageTag(language).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
