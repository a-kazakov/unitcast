package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.toDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FunctionsTest {
    private val one = number("1")
    private val two = number("2")

    private val plainFunctions =
        mapOf(
            call(MathFunction.SquareRoot, number("16")) to "4",
            call(MathFunction.CubeRoot, number("-27")) to "-3",
            call(MathFunction.AnyRoot, number("-32"), number("5")) to "-2",
            call(MathFunction.Power, two, number("-1")) to "0.5",
            call(MathFunction.Factorial, number("5")) to "120",
            call(MathFunction.Absolute, number("-5")) to "5",
            call(MathFunction.Sign, number("-5")) to "-1",
            call(MathFunction.Truncate, number("-1.5")) to "-1",
            call(MathFunction.Floor, number("-1.5")) to "-2",
            call(MathFunction.Ceiling, number("-1.5")) to "-1",
            call(MathFunction.Round, number("-2.5")) to "-3",
            call(MathFunction.Average, one, two, number("6")) to "3",
            call(MathFunction.Median, number("6"), one, two) to "2",
            call(MathFunction.Median, number("6"), one, two, number("3")) to "2.5",
            call(MathFunction.Sum, one, two) to "3",
            call(MathFunction.Minimum, two, one) to "1",
            call(MathFunction.Maximum, one, two) to "2",
            call(MathFunction.StandardDeviation, one, two, number("3")) to "1",
            call(MathFunction.Variance, one, two, number("6")) to "7",
            call(MathFunction.Hypotenuse, two, number("3"), number("6")) to "7",
            call(MathFunction.Modulo, number("-7"), number("3")) to "2",
            call(MathFunction.NaturalLogarithm, one) to "0",
            call(MathFunction.Logarithm, number("1024"), two) to "10",
            call(MathFunction.Exponential, number("0")) to "1",
        )

    private val angleFunctions =
        mapOf(
            call(MathFunction.Sine, quantity("180 degree")) to "0",
            call(MathFunction.Cosine, quantity("60 degree")) to "0.5",
            call(MathFunction.Tangent, quantity("45 degree")) to "1",
            call(MathFunction.Cotangent, quantity("90 degree")) to "0",
            call(MathFunction.Secant, quantity("60 degree")) to "2",
            call(MathFunction.Cosecant, quantity("30 degree")) to "2",
            call(MathFunction.ArcSine, number("0")) to "0",
            call(MathFunction.ArcCosine, one) to "0",
            call(MathFunction.ArcTangent, number("0")) to "0",
            call(MathFunction.ArcCotangent, number("-1")) / quantity("135 degree") to "1",
            call(MathFunction.ArcSecant, one) to "0",
            call(MathFunction.ArcCosecant, two) / quantity("30 degree") to "1",
        )

    private val hyperbolicFunctions =
        mapOf(
            call(MathFunction.HyperbolicSine, number("0")) to "0",
            call(MathFunction.HyperbolicCosine, number("0")) to "1",
            call(MathFunction.HyperbolicTangent, number("0")) to "0",
            call(MathFunction.HyperbolicCotangent, number("100")) to "1",
            call(MathFunction.InverseHyperbolicSine, number("0")) to "0",
            call(MathFunction.InverseHyperbolicCosine, one) to "0",
            call(MathFunction.InverseHyperbolicTangent, number("0")) to "0",
            call(MathFunction.InverseHyperbolicCotangent, number("1e15")) * number("1e15") to "1",
        )

    private val countingFunctions =
        mapOf(
            call(MathFunction.GreatestCommonDivisor, number("12"), number("18")) to "6",
            call(MathFunction.LeastCommonMultiple, number("4"), number("6")) to "12",
            call(MathFunction.Combinations, number("5"), two) to "10",
            call(MathFunction.Permutations, number("5"), two) to "20",
        )

    @Test
    fun `every function has a value`() {
        val expected = plainFunctions + angleFunctions + hyperbolicFunctions + countingFunctions

        expected.forEach { (tree, value) -> assertSame(number(value), tree) }
        assertEquals(
            MathFunction.entries.toSet(),
            expected.keys.map { ((it as? Binary)?.left ?: it) as Call }.map { it.function }.toSet(),
        )
    }

    @Test
    fun `whole turns do not change an angle`() {
        assertSame(number("0"), call(MathFunction.Sine, quantity("1080 degree")))
        assertSame(number("0"), call(MathFunction.Cosine, quantity("-3690 degree")))
        assertSame(number("0.5"), call(MathFunction.Sine, quantity("360000000030 degree")))
        assertEquals(Reason.OutOfDomain, reason(call(MathFunction.Tangent, quantity("810 degree"))))
    }

    @Test
    fun `some arguments have no result`() {
        val outOfDomain =
            listOf(
                call(MathFunction.SquareRoot, number("-4")),
                call(MathFunction.NaturalLogarithm, number("0")),
                call(MathFunction.Logarithm, number("-1"), two),
                call(MathFunction.Logarithm, two, one),
                call(MathFunction.Logarithm, two, number("0")),
                call(MathFunction.Logarithm, two, number("-2")),
                call(MathFunction.AnyRoot, two, number("0")),
                call(MathFunction.AnyRoot, number("-4"), two),
                call(MathFunction.Factorial, number("-1")),
                call(MathFunction.Factorial, number("1.5")),
                call(MathFunction.Variance, one),
                call(MathFunction.Cotangent, quantity("180 degree")),
                call(MathFunction.Secant, quantity("90 degree")),
                call(MathFunction.Cosecant, quantity("0 degree")),
                call(MathFunction.ArcSecant, number("0.5")),
                call(MathFunction.ArcCosecant, number("0")),
                call(MathFunction.HyperbolicCotangent, number("0")),
                call(MathFunction.InverseHyperbolicCosine, number("0.5")),
                call(MathFunction.InverseHyperbolicTangent, one),
                call(MathFunction.InverseHyperbolicCotangent, one),
                call(MathFunction.ArcSine, number("1.1")),
                call(MathFunction.ArcCosine, number("-1.1")),
                call(MathFunction.Tangent, quantity("90 degree")),
                call(MathFunction.GreatestCommonDivisor, number("1.5"), two),
                call(MathFunction.StandardDeviation, one),
                call(MathFunction.Combinations, number("-5"), two),
                number("-8") power number("0.3"),
            )

        outOfDomain.forEach { assertEquals(Reason.OutOfDomain, reason(it), it.toString()) }
    }

    @Test
    fun `rounding happens in the unit as it is written`() {
        assertSame(quantity("6 foot"), call(MathFunction.Round, quantity("5 foot") + quantity("7 inch")))
        assertSame(quantity("20 celsius"), call(MathFunction.Floor, quantity("20.7 celsius")))
        assertSame(percent("13"), call(MathFunction.Round, percent("12.5")))
        assertEquals("foot", sourceOf(call(MathFunction.Floor, quantity("5.5 foot"))))
    }

    @Test
    fun `a deviation of temperatures counts from the zero of the scale`() {
        val deviation = call(MathFunction.StandardDeviation, quantity("20 celsius"), quantity("20 celsius"))

        assertSame(quantity("0 celsius"), deviation)
    }

    @Test
    fun `roots are exact, or have forty digits`() {
        val root: Node = call(MathFunction.SquareRoot, two)

        assertSame(number("0.5"), call(MathFunction.SquareRoot, number("0.25")))
        assertEquals("1.41421356237309504880168872420", root(decimal("2"), 2).let { floorOf(it, 29) })
        assertSame(number("4"), number("8") power (two / number("3")))
        assertEquals("1.00000000000000000000", floorOf(amount(root * root / two).value + decimal("1e-30"), 20))
    }

    @Test
    fun `a power that is too long to be exact has fifty digits`() {
        val large = amount(call(MathFunction.Exponential, number("100"))).value
        val growth = amount(number("1.000001") power number("1000000")).value
        val negative = amount(number("-1.000001") power number("-1000001")).value

        assertEquals("2.68811714181614E+43", large.toDecimal(15).toString())
        assertEquals("2.71828046931938", growth.toDecimal(15).toPlainString())
        assertEquals("-0.367879257", negative.toDecimal(9).toPlainString())
        assertEquals("3.147E-18", amount(call(MathFunction.Exponential, number("-40.3"))).value.toDecimal(4).toString())
    }

    @Test
    fun `turns and angles are compared as turns`() {
        val slow = quantity("30 revolution/minute")
        val fast = quantity("1 hertz")

        assertSame(quantity("60 revolution/minute"), call(MathFunction.Maximum, slow, fast))
        assertSame(quantity("45 revolution/minute"), call(MathFunction.Average, slow, fast))
        assertSame(quantity("0.75 hertz"), call(MathFunction.Average, fast, slow))
    }

    @Test
    fun `logarithms work outside the range of a double`() {
        assertSame(number("400"), call(MathFunction.Logarithm, number("1e400"), number("10")))
        assertSame(number("-400"), call(MathFunction.Logarithm, number("1e-400"), number("10")))
    }

    /** The first [digits] after the point. */
    private fun floorOf(value: Fraction, digits: Int): String =
        floor(value * decimal("1e$digits")).toBigDecimal().movePointLeft(digits).toPlainString()
}
