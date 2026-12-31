package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow

private val circular = listOf(
    MathFunction.Sine,
    MathFunction.Cosine,
    MathFunction.Tangent,
    MathFunction.Cotangent,
    MathFunction.Secant,
    MathFunction.Cosecant,
)
private val inverse = listOf(
    MathFunction.ArcSine,
    MathFunction.ArcCosine,
    MathFunction.ArcTangent,
    MathFunction.ArcCotangent,
    MathFunction.ArcSecant,
    MathFunction.ArcCosecant,
)

class ExactEvaluatorTest {
    private val exact =
        ExactEvaluator(Conversion(ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))))
    private val pi = ConstantValue(Constant.Pi, nowhere)

    private val ExactNumber.value: Double
        get() = terms.sumOf {
            val size = it.size.numerator.toDouble() / it.size.denominator.toDouble()
            size * it.radicand.toDouble().pow(1.0 / it.degree) * PI.pow(it.powerOfPi)
        }

    /** The [tree] has an exact number, and it is the one of the other evaluator. */
    private fun assertSame(tree: Node, name: String) {
        val number = checkNotNull(exact.numberOf(tree)) { name }
        val value = checkNotNull(amount(tree).value.realOrNull()) { name }
        val expected = value.numerator.toBigDecimal().divide(value.denominator.toBigDecimal(), MathContext.DECIMAL64)
        assertEquals(expected.toDouble(), number.value, 1e-9 * maxOf(1.0, abs(number.value)), name)
    }

    @Test
    fun `a circular function has the same value as with digits, or no exact one`() {
        var count = 0
        for (step in -150..150) {
            val angle = number("$step") * pi / number("60")
            circular.map { call(it, angle) }.filter { exact.numberOf(it) != null }.forEach {
                assertSame(it, "$it")
                count++
            }
        }
        // Every whole share of a twelfth and of a fifth, where the function has a value.
        assertTrue(count > 300, "$count")
    }

    @Test
    fun `an inverse function finds the angle that its function starts from`() {
        val two = number("2")
        val roots = listOf("0", "1", "2", "3", "4").map { call(MathFunction.SquareRoot, number(it)) }
        val sizes = roots + roots.map { it / two }
        val values = sizes + sizes.map { -it }
        inverse.forEach { function ->
            val found = values.map { call(function, it) }.filter { exact.numberOf(it) != null }
            assertTrue(found.size >= 3, "$function: ${found.size}")
            found.forEach { assertSame(it, "$it") }
        }
    }

    @Test
    fun `operations keep the exact value`() {
        val root = call(MathFunction.SquareRoot, number("12"))
        val sum = root + number("1") / number("3")
        listOf(
            root, sum, sum * sum, number("1") / sum, sum power number("3"), root power number("-1"), -sum - root,
            number("8") power number("0.5"), number("0.75") power number("1.5"), root * pi / number("7"),
            call(MathFunction.CubeRoot, number("-16")), call(MathFunction.Hypotenuse, number("1"), number("2")),
            call(MathFunction.StandardDeviation, number("1"), number("2"), number("4")),
            call(MathFunction.Average, number("1"), root), percent("30") * root,
        ).forEach { assertSame(it, "$it") }
        assertEquals(Fraction.of(12), exact.numberOf(root * root)?.fraction)
        assertEquals(ExactNumber.Zero, exact.numberOf(root - number("2") * call(MathFunction.SquareRoot, number("3"))))
    }

    @Test
    fun `an angle is exact in every unit that has no turns`() {
        val angle = call(MathFunction.ArcTangent, number("1"))
        assertEquals(Fraction.of(45), exact.numberOf(angle, UnitData.expression("degree"))?.fraction)
        val quarter = ExactNumber.Pi / ExactNumber.of(Fraction.of(4))
        assertEquals(quarter, exact.numberOf(angle, UnitData.expression("radian")))
        assertEquals(Fraction.of(1, 2), exact.numberOf(call(MathFunction.Sine, quantity("30 degree")))?.fraction)
    }

    @Test
    fun `a step without an exact value ends the calculation`() {
        val one = number("1")
        listOf(
            call(MathFunction.Sine, one),
            call(MathFunction.Sine, one) - call(MathFunction.Sine, one),
            call(MathFunction.NaturalLogarithm, number("2")),
            ConstantValue(Constant.E, nowhere),
            number("2") power call(MathFunction.SquareRoot, number("2")),
            call(MathFunction.SquareRoot, pi),
            call(MathFunction.SquareRoot, number("-1")),
            one / (one - one),
            call(MathFunction.Tangent, pi / number("2")),
            quantity("5 EUR"),
            quantity("20 celsius"),
            number("10") power number("1000"),
        ).forEach { assertNull(exact.numberOf(it), "$it") }
        assertNotNull(exact.numberOf(one))
    }
}
