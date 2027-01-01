package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.PrintedWords
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal
import java.time.ZoneId

/** Words for arithmetic only, unless a test adds [roles]. */
internal class TinyLanguage(override val roles: List<RoleWord> = emptyList()) :
    LanguagePack,
    LanguageWords {
    override val code: String = "tiny"
    override val languages: List<LanguageWords> = listOf(this)
    override val operators: List<OperatorWord> =
        listOf(OperatorWord("plus", Operator.Add), OperatorWord("shared among", Operator.Divide))
    override val powerSuffixes: List<PowerWord> = listOf(PowerWord("squared", 2))
    override val powerPrefixes: List<PowerWord> = listOf(PowerWord("cubic", 3))
    override val functions: List<FunctionName> =
        listOf(
            FunctionName("root", MathFunction.SquareRoot),
            FunctionName("sine", MathFunction.Sine),
            FunctionName("biggest", MathFunction.Maximum),
            FunctionName("log", MathFunction.Logarithm, lastArgument = BigDecimal.TEN, isIndexed = true),
            FunctionName("tenlog", MathFunction.Logarithm, lastArgument = BigDecimal.TEN),
            FunctionName("arcsine", MathFunction.ArcSine),
            FunctionName("nearest", MathFunction.Round),
            FunctionName("pick", MathFunction.Combinations),
        )
    override val constants: List<ConstantName> = listOf(ConstantName("pi", Constant.Pi, isCircular = true))
    override val numberWords: List<NumberWord> = emptyList()
    override val numberSuffixes: List<NumberSuffix> =
        listOf(
            NumberSuffix("z", BigDecimal(1000), standsAlone = true),
            NumberSuffix("M", BigDecimal(1_000_000)),
            NumberSuffix("lots", BigDecimal(1_000_000)),
        )
    override val numberSyntax: NumberSyntax = NumberSyntax(listOf('e', 'E'), mapOf('x' to 16, 'b' to 2))
    override val calendar: CalendarWords = CalendarWords(emptyMap(), emptyMap())
    override val zones: ZoneNames = NoZones
    override val units: UnitNames = UnitNames { unit, place -> if (place.isOne) unit.id else unit.id + "s" }
    override val ignoredEndings: Set<String> = setOf("=", "?")
    override val printed: PrintedWords =
        PrintedWords(
            date = { "Moon" + ('a' + it.monthValue - 1) + " ${it.dayOfMonth}, " + it.year.toString().padStart(4, '0') },
            time = { digits, isEarly -> digits + if (isEarly) " early" else " late" },
            percent = "%",
            timestamp = "stamp",
            numberBase = "base",
            moment = { date, time -> "$date, $time" },
            day = "which weekday",
            notation = { it.name.lowercase() },
        )
}

/** Whether a unit at this place is in the singular. */
internal val UnitPlace.isOne: Boolean
    get() = when (this) {
        is UnitPlace.After -> number?.compareTo(BigDecimal.ONE) == 0
        UnitPlace.Each -> true
        UnitPlace.Alone -> false
    }

private object NoZones : ZoneNames {
    override fun isBeginning(phrase: String): Boolean = false

    override fun meaningsOf(phrase: String, languages: List<String>): List<NamedZone> = emptyList()

    override fun nameOf(zone: ZoneId): NamedZone = NamedZone(zone, "here")
}
