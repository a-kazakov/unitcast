package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.language.otherLanguageCodes

/**
 * The BCP 47 codes of all languages that a query can be written in. There are no regional variants: `pt` is every
 * Portuguese, and `zh` reads both scripts.
 */
public fun supportedLanguages(): List<String> = languageCodes

/** The supported language of a BCP 47 [tag] with or without a script and a region, such as `en-GB`; `null` if none. */
public fun languageOf(tag: String): String? = tag.substringBefore('-').lowercase().let { code ->
    (otherLanguageCodes[code] ?: code).takeIf { it in languageCodes }
}

/** Those of the [languages] that are supported. Without any, it is the first language of all. */
internal fun knownLanguages(languages: List<String>): List<String> =
    languages.filter { it in languageCodes }.distinct().ifEmpty { languageCodes.take(1) }
