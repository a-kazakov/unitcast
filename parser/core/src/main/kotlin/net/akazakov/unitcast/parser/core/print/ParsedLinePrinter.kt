package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.tree.Node

/**
 * Writes a tree as a formula with numbers, units, dates, functions, parentheses and the signs
 * `+ − × ÷ ^ →`, or `←` in a line that has letters written from right to left. The formula has the
 * meaning of the tree when it is parsed in the same locale.
 */
public class ParsedLinePrinter(private val language: LanguagePack) {
    private val words = FormulaWords(language)

    /** The [units] are the names that the line uses, if they are not those of the language. */
    public fun print(tree: Node, locale: LocaleData, units: UnitNames = language.units): ParsedLine =
        FormulaWriter(words, locale, units).apply { write(tree) }.finish()
}
