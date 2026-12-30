package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Vocabulary

/** The ids, which are the English names, and the prefixes. The languages have all other spellings. */
internal object UnitVocabulary : Vocabulary {
    override val names: Set<String> =
        UnitData.definitions.map { it.unit.id }.flatMap { listOf(it, it.replace('-', ' ')) }.toSet() +
            allPrefixes.map { it.id }

    override val symbols: Set<String> = emptySet()
}
