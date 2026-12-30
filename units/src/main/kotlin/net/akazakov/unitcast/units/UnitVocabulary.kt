package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Vocabulary

/** The spellings and prefixes of all units, in the module that defines them. */
internal object UnitVocabulary : Vocabulary {
    private val length = UnitData.unit("meter").dimension

    override val names: Set<String> =
        UnitData.spellings.filterNot { it.caseSensitive }.map { it.text }.toSet() + allPrefixes.map { it.word }

    /** People also write powers of a length without a sign, as in `m2`. */
    override val symbols: Set<String> =
        UnitData.spellings.filter { it.caseSensitive }.flatMap { spelling ->
            val isLength = spelling.reading.factors.singleOrNull()?.unit?.dimension == length
            if (isLength) listOf(spelling.text, spelling.text + "2", spelling.text + "3") else listOf(spelling.text)
        }.toSet()
}
