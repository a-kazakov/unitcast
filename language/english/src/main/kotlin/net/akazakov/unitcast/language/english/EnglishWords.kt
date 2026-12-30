package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Operator

/** Phrases for each role. A role with its own name as the only phrase stands in [plainRoles]. */
private val phrasesByRole: Map<String, List<String>> =
    mapOf(
        "at" to listOf("at", "@"),
        "off" to listOf("off", "off of"),
        "ordinal" to listOf("st", "nd", "rd", "th"),
        "percent" to listOf("%", "percent", "per cent"),
        "more-than" to listOf("more than"),
        "less-than" to listOf("less than"),
        "until" to listOf("until", "till"),
        "article" to listOf("a", "an"),
        "each" to listOf("each", "every"),
        "decimal-mark" to listOf("point"),
        "before-noon" to listOf("am", "a.m."),
        "after-noon" to listOf("pm", "p.m."),
    )

private val plainRoles =
    listOf("per", "for", "over", "in", "to", "into", "of", "on", "by", "choose", "after", "before", "from") +
        listOf("ago", "between", "and", "base", "unix", "now", "today", "tomorrow", "yesterday", "noon", "midnight") +
        listOf("this", "next", "last")

private val radixes = mapOf("hex" to 16, "hexadecimal" to 16, "binary" to 2, "octal" to 8, "decimal" to 10)

internal val roleWords: List<RoleWord> =
    plainRoles.map { RoleWord(it, WordRole(it)) } +
        phrasesByRole.flatMap { (role, phrases) -> phrases.map { RoleWord(it, WordRole(role)) } } +
        radixes.map { (word, radix) -> RoleWord(word, WordRole("radix"), radix) } +
        RoleWord("T", WordRole("iso-separator"), caseSensitive = true) +
        RoleWord("Z", WordRole("iso-utc"), caseSensitive = true)

internal val operatorWords: List<OperatorWord> =
    listOf(
        OperatorWord("plus", Operator.Add),
        OperatorWord("minus", Operator.Subtract),
        OperatorWord("times", Operator.Multiply),
        OperatorWord("x", Operator.Multiply),
        OperatorWord("multiplied by", Operator.Multiply),
        OperatorWord("divided by", Operator.Divide),
        OperatorWord("to the power of", Operator.Power),
    )

internal val powerSuffixWords: List<PowerWord> = listOf(PowerWord("squared", 2), PowerWord("cubed", 3))

internal val powerPrefixWords: List<PowerWord> =
    listOf(PowerWord("square", 2), PowerWord("sq", 2), PowerWord("cubic", 3), PowerWord("cu", 3))

/** The parsed line prints the first name of each, which says what the others leave open. */
internal val functionNames: List<FunctionName> =
    mapOf(
        MathFunction.SquareRoot to listOf("sqrt"),
        MathFunction.CubeRoot to listOf("cbrt"),
        MathFunction.Absolute to listOf("abs"),
        MathFunction.Floor to listOf("floor"),
        MathFunction.Ceiling to listOf("ceil"),
        MathFunction.Round to listOf("round"),
        MathFunction.Average to listOf("average", "avg", "mean"),
        MathFunction.Median to listOf("median"),
        MathFunction.Sum to listOf("sum"),
        MathFunction.Minimum to listOf("min"),
        MathFunction.Maximum to listOf("max"),
        MathFunction.StandardDeviation to listOf("sample stdev", "stdev"),
        MathFunction.NaturalLogarithm to listOf("ln"),
        MathFunction.DecimalLogarithm to listOf("log10", "log"),
        MathFunction.BinaryLogarithm to listOf("log2"),
        MathFunction.Exponential to listOf("exp"),
        MathFunction.Sine to listOf("sin"),
        MathFunction.Cosine to listOf("cos"),
        MathFunction.Tangent to listOf("tan"),
        MathFunction.ArcSine to listOf("asin"),
        MathFunction.ArcCosine to listOf("acos"),
        MathFunction.ArcTangent to listOf("atan"),
        MathFunction.GreatestCommonDivisor to listOf("gcd"),
        MathFunction.LeastCommonMultiple to listOf("lcm"),
        MathFunction.Combinations to listOf("nCr"),
        MathFunction.Permutations to listOf("nPr"),
    ).flatMap { (function, phrases) -> phrases.map { FunctionName(it, function) } }

internal val constantNames: List<ConstantName> =
    listOf(ConstantName("pi", Constant.Pi), ConstantName("π", Constant.Pi), ConstantName("e", Constant.E))
