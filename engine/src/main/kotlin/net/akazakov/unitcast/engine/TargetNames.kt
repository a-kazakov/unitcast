package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import kotlin.math.abs

/** What the parsed line writes for the words of a [target] that means several units or places in the query [text]. */
internal class TargetNames(private val text: String, private val target: Target?, private val unitText: UnitText) {
    /** The [line] with the [word] itself instead of one of its meanings. */
    fun write(line: ParsedLine, word: AmbiguousWord): ParsedLine {
        val factor = target?.units().orEmpty().flatMap { it.factors }.find { it.span == word.span }
        // As in `g/100 ml`.
        val count = factor?.unit?.takeUnless { it.isSingle }?.let { "${it.count} " }.orEmpty()
        return line.renamed(word.span, count + nameOf(word), powerOf(word, factor))
    }

    fun textOf(word: AmbiguousWord): String = text.substring(word.span.start, word.span.end)

    /** The power of the [word] in the target: 2 for `ft²`, whatever power of another unit a foot is. */
    private fun powerOf(word: AmbiguousWord, factor: UnitFactor?): Int {
        val own = (word.selected as? UnitReading)?.factors?.first()
        return if (factor == null || own == null) 1 else abs(factor.exponent / own.exponent)
    }

    /** What the names of the places have in common, or else the [word] as it is in the query. */
    private fun nameOf(word: AmbiguousWord): String {
        val names = word.options.map { if (it is ZoneReading) unitText.name(it) else "" }
        val common = names.reduce { all, name -> all.commonPrefixWith(name) }.trimEnd { !it.isLetterOrDigit() }
        val isName = common.isNotEmpty() && names.none { it.getOrNull(common.length)?.isLetterOrDigit() == true }
        return if (isName) common else textOf(word)
    }
}
