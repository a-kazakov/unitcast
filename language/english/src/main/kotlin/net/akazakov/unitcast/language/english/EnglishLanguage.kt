package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.PrintedWords
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.ZoneNames

/** The English words of a query. */
public object EnglishLanguage : LanguagePack {
    override val roles: List<RoleWord> = roleWords
    override val operators: List<OperatorWord> = operatorWords
    override val powerSuffixes: List<PowerWord> = powerSuffixWords
    override val powerPrefixes: List<PowerWord> = powerPrefixWords
    override val functions: List<FunctionName> = functionNames
    override val constants: List<ConstantName> = constantNames
    override val numberWords: List<NumberWord> = englishNumberWords
    override val numberSuffixes: List<NumberSuffix> = englishNumberSuffixes
    override val numberSyntax: NumberSyntax = englishNumberSyntax
    override val calendar: CalendarWords = englishCalendar
    override val zones: ZoneNames = EnglishZones
    override val ignoredEndings: Set<String> = setOf("=", "?")
    override val printed: PrintedWords = printedWords
}

/** How numbers and dates are written in the United States. */
public val enUs: LocaleData =
    LocaleData(region = "US", decimalSeparator = '.', groupSeparator = ',', dateOrder = DateOrder.MonthFirst)
