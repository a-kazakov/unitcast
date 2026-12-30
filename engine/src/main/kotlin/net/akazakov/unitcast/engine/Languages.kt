package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.parser.core.language.LanguagePack

/** The words of each language by its BCP 47 code. The first one is there for users who speak none of them. */
private val packs: Map<String, LanguagePack> = mapOf("en" to EnglishLanguage)

/**
 * The BCP 47 codes of all languages that a query can be written in. There are no regional variants: `pt` is every
 * Portuguese, and `zh` reads both scripts.
 */
public fun supportedLanguages(): List<String> = packs.keys.toList()

/** The supported language of a BCP 47 [tag] with or without a script and a region, such as `en-GB`; `null` if none. */
public fun languageOf(tag: String): String? = tag.substringBefore('-').lowercase().takeIf { it in packs }

/** The words of the [languages] in this order. Without a supported one, it is the first language of all. */
internal fun packsOf(languages: List<String>): List<LanguagePack> =
    languages.distinct().mapNotNull(packs::get).ifEmpty { listOf(packs.values.first()) }
