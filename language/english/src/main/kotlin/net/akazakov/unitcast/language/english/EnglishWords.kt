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
import java.math.BigDecimal

/** Phrases for each role. A role with its own name as the only phrase stands in [plainRoles]. */
private val phrasesByRole: Map<String, List<String>> =
    mapOf(
        "at" to listOf("at", "@"),
        "off" to listOf("off", "off of"),
        "ordinal" to listOf("st", "nd", "rd", "th"),
        "percent" to listOf("%", "percent", "per cent"),
        "more-than" to listOf("more than"),
        "modulo" to listOf("mod"),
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

/**
 * The parsed line prints the first name of each, which says what the others leave open. The other names of the circular
 * and hyperbolic functions are the notations of different countries, by the alphabet: `cosec` in Britain, `cotan` and
 * `sh` in France, `ctg` in Poland, `tgh` in Portugal.
 */
internal val functionNames: List<FunctionName> =
    mapOf(
        MathFunction.SquareRoot to listOf("sqrt", "√"),
        MathFunction.CubeRoot to listOf("cbrt", "∛"),
        MathFunction.Power to listOf("pow"),
        MathFunction.Absolute to listOf("abs"),
        MathFunction.Re to listOf("re"),
        MathFunction.Im to listOf("im"),
        MathFunction.Conjugate to listOf("conj"),
        MathFunction.Argument to listOf("arg"),
        MathFunction.Sign to listOf("sign", "sgn", "signum"),
        MathFunction.Truncate to listOf("trunc", "truncate"),
        MathFunction.Floor to listOf("floor"),
        MathFunction.Ceiling to listOf("ceil", "ceiling"),
        MathFunction.Round to listOf("round"),
        MathFunction.Average to listOf("average", "avg", "mean"),
        MathFunction.Median to listOf("median"),
        MathFunction.Sum to listOf("sum"),
        MathFunction.Minimum to listOf("min", "minimum"),
        MathFunction.Maximum to listOf("max", "maximum"),
        MathFunction.StandardDeviation to listOf("sample stdev", "stdev", "stddev"),
        MathFunction.Variance to listOf("sample var", "var", "variance", "sample variance"),
        MathFunction.Hypotenuse to listOf("hypot"),
        MathFunction.Modulo to listOf("mod"),
        MathFunction.Factorial to listOf("factorial"),
        MathFunction.NaturalLogarithm to listOf("ln"),
        MathFunction.Exponential to listOf("exp"),
        MathFunction.Sine to listOf("sin"),
        MathFunction.Cosine to listOf("cos"),
        MathFunction.Tangent to listOf("tan", "tg"),
        MathFunction.Cotangent to listOf("cot", "cotan", "cotg", "ctg"),
        MathFunction.Secant to listOf("sec"),
        MathFunction.Cosecant to listOf("csc", "cosec"),
        MathFunction.ArcSine to listOf("asin", "arcsin"),
        MathFunction.ArcCosine to listOf("acos", "arccos"),
        MathFunction.ArcTangent to listOf("atan", "arctan", "arctg", "atg"),
        MathFunction.ArcCotangent to listOf("acot", "actg", "arccot", "arccotan", "arccotg", "arcctg"),
        MathFunction.ArcSecant to listOf("asec", "arcsec"),
        MathFunction.ArcCosecant to listOf("acsc", "acosec", "arccosec", "arccsc"),
        MathFunction.HyperbolicSine to listOf("sinh", "sh"),
        MathFunction.HyperbolicCosine to listOf("cosh", "ch"),
        MathFunction.HyperbolicTangent to listOf("tanh", "tgh", "th"),
        MathFunction.HyperbolicCotangent to listOf("coth", "ctgh", "cth"),
        MathFunction.InverseHyperbolicSine to listOf("asinh", "arcsh", "arcsinh", "arsh", "arsinh"),
        MathFunction.InverseHyperbolicCosine to listOf("acosh", "arcch", "arccosh", "arch", "arcosh"),
        MathFunction.InverseHyperbolicTangent to listOf("atanh", "arctanh", "artanh", "arth"),
        MathFunction.InverseHyperbolicCotangent to listOf("acoth", "arccoth", "arcoth", "arcth"),
        MathFunction.GreatestCommonDivisor to listOf("gcd"),
        MathFunction.LeastCommonMultiple to listOf("lcm"),
        MathFunction.Combinations to listOf("nCr"),
        MathFunction.Permutations to listOf("nPr"),
    ).flatMap { (function, phrases) -> phrases.map { FunctionName(it, function) } } +
        FunctionName("log", MathFunction.Logarithm, lastArgument = BigDecimal.TEN, isIndexed = true) +
        FunctionName("lg", MathFunction.Logarithm, lastArgument = BigDecimal.TEN) +
        FunctionName("lb", MathFunction.Logarithm, lastArgument = BigDecimal(2)) +
        FunctionName("root", MathFunction.AnyRoot, lastArgument = BigDecimal(2), isIndexed = true)

/** Exponents and arguments with the imaginary unit are angles in radians, as in Euler's formula. */
private val circularConstants = setOf(Constant.Pi, Constant.Tau, Constant.ImaginaryUnit)

internal val constantNames: List<ConstantName> =
    mapOf(
        Constant.Pi to listOf("pi", "π"),
        Constant.Tau to listOf("tau", "τ"),
        Constant.E to listOf("e"),
        Constant.Phi to listOf("phi", "φ"),
        Constant.ImaginaryUnit to listOf("i"),
        Constant.Infinity to listOf("∞", "inf", "infinity"),
    ).flatMap { (constant, phrases) ->
        phrases.map {
            ConstantName(
                it,
                constant,
                isCircular = constant in circularConstants,
            )
        }
    }
