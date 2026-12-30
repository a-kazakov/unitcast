package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.toDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScalarTest {
    private val i = ConstantValue(Constant.ImaginaryUnit, nowhere)
    private val pi = ConstantValue(Constant.Pi, nowhere)
    private val e = ConstantValue(Constant.E, nowhere)
    private val infinity = ConstantValue(Constant.Infinity, nowhere)

    private fun complex(real: String, imaginary: String): Node = number(real) + number(imaginary) * i

    private fun valueOf(tree: Node): Scalar = amount(tree).value

    private fun assertClose(real: String, imaginary: String, tree: Node) {
        val value = valueOf(tree) as Scalar.Finite
        val isClose = listOf(value.real - decimal(real), value.imaginary - decimal(imaginary))
            .all { it.absolute() < decimal("1e-12") }
        assertTrue(isClose) { "$value is not $real + ${imaginary}i" }
    }

    @Test
    fun `arithmetic with complex numbers is exact`() {
        assertSame(complex("11", "-2"), complex("3", "4") * complex("1", "-2"))
        assertSame(complex("-1", "2"), complex("3", "4") / complex("1", "-2"))
        assertSame(number("0") - number("0.5") * i, number("1") / (number("2") * i))
        assertSame(number("32") * i, complex("1", "1") power number("10"))
        assertSame(complex("0.5", "-0.5"), complex("1", "1") power number("-1"))
        assertSame(number("5"), call(MathFunction.Absolute, complex("3", "4")))
    }

    @Test
    fun `a result without an imaginary part is an ordinary number`() {
        assertEquals(Fraction.of(-1), real(e power (i * pi)))
        assertEquals(Fraction.of(0), real((e power (i * pi)) + number("1")))
        assertEquals(Fraction.of(2), real(call(MathFunction.Factorial, complex("2", "0"))))
        val quarter = e power (i * pi / number("4"))
        assertEquals(Fraction.of(-1), real(call(MathFunction.Round, quarter power number("4"))))
    }

    @Test
    fun `an error of the machine does not choose another principal value`() {
        val minusOne = (e power (i * pi / number("3"))) power number("3")
        assertClose("0", "1", call(MathFunction.SquareRoot, minusOne))
        assertClose("0", "1", minusOne power number("0.5"))
        assertClose("0", "3.141592653589793", call(MathFunction.NaturalLogarithm, minusOne))
        assertClose("3.141592653589793", "0", call(MathFunction.Argument, minusOne))
    }

    @Test
    fun `parts that are too large for the machine have a direction or are an error`() {
        assertClose("1.1071487177940904", "0", call(MathFunction.Argument, number("1e400") * complex("1", "2")))
        assertClose("-2.0344439357957027", "0", call(MathFunction.Argument, number("1e-400") * complex("-1", "-2")))
        listOf(MathFunction.Sine, MathFunction.Cosecant, MathFunction.Cosine, MathFunction.Tangent).forEach {
            assertEquals(Reason.TooLarge, reason(call(it, number("1000") * i)))
        }
    }

    @Test
    fun `powers, roots and logarithms have the principal value`() {
        assertSame(number("2") * i, call(MathFunction.SquareRoot, number("-4")))
        assertSame(number("-8") * i, number("-4") power number("1.5"))
        assertSame(number("-2"), call(MathFunction.CubeRoot, number("-8")))
        assertClose("-1", "0", call(MathFunction.AnyRoot, number("-1"), number("101")))
        assertClose("-0.5", "0", call(MathFunction.AnyRoot, number("-8"), number("-3")))
        assertClose("1", "1.7320508075688773", number("-8") power (number("1") / number("3")))
        assertClose("0", "3.141592653589793", call(MathFunction.NaturalLogarithm, number("-1")))
        assertClose("0.20787957635076193", "0", i power i)
        assertClose("0.7071067811865476", "0.7071067811865476", call(MathFunction.SquareRoot, i))
    }

    @Test
    fun `circular and hyperbolic functions know complex numbers`() {
        assertClose("0", "1.1752011936438014", call(MathFunction.Sine, i))
        assertClose("1.5430806348152437", "0", call(MathFunction.Cosine, i))
        assertClose("0.2717525853195118", "1.0839233273386946", call(MathFunction.Tangent, complex("1", "1")))
        assertClose("0", "1", call(MathFunction.HyperbolicSine, i * pi / number("2")))
        assertClose("0", "1.5574077246549023", call(MathFunction.HyperbolicTangent, i))
    }

    @Test
    fun `complex numbers have no order, are no count and move no date`() {
        val impossible = listOf(MathFunction.Round, MathFunction.Floor, MathFunction.Sign, MathFunction.Factorial)
            .map { call(it, i) } +
            listOf(call(MathFunction.Maximum, i, number("2")), call(MathFunction.Maximum, infinity, i))

        impossible.forEach { assertEquals(Reason.OutOfDomain, reason(it), it.toString()) }
        assertEquals(Reason.OutOfDomain, reason(moment("2026-12-30T00:00:00") + quantity("1 day") * infinity))
    }

    @Test
    fun `infinity is a value where a limit exists`() {
        val positive = listOf(
            infinity + number("1"),
            infinity * number("2"),
            infinity / number("2"),
            infinity power number("0.5"),
            number("2") power infinity,
            number("0.5") power -infinity,
            call(MathFunction.CubeRoot, infinity),
            call(MathFunction.HyperbolicCosine, -infinity),
            call(MathFunction.InverseHyperbolicTangent, number("1")),
            call(MathFunction.Maximum, number("3"), infinity),
        )
        val zero = listOf(number("1") / infinity, infinity power number("-1"), number("0.5") power infinity)

        positive.forEach { assertEquals(Scalar.Infinite.Positive, valueOf(it), it.toString()) }
        zero.forEach { assertEquals(Scalar.Zero, valueOf(it), it.toString()) }
        assertEquals(Scalar.Infinite.Negative, valueOf(-infinity power number("3")))
        assertEquals(Scalar.Infinite.Negative, valueOf(call(MathFunction.NaturalLogarithm, number("0"))))
        assertSame(number("1"), call(MathFunction.HyperbolicTangent, infinity))
    }

    @Test
    fun `what can have any limit is undefined`() {
        val undefined = listOf(
            number("0") / number("0"),
            infinity - infinity,
            number("0") * infinity,
            infinity / infinity,
            infinity * i,
            number("1") power infinity,
            call(MathFunction.Sine, infinity),
        )

        undefined.forEach { assertEquals(Reason.Undefined, reason(it), it.toString()) }
    }

    @Test
    fun `a large result is not infinite`() {
        assertEquals(
            "572957.795",
            real(call(MathFunction.Tangent, quantity("89.9999 degree"))).toDecimal(9).toPlainString(),
        )
        assertEquals(Reason.TooLarge, reason(call(MathFunction.HyperbolicSine, number("1000"))))
    }
}
