package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Operator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EvaluatorTest {
    @Test
    fun `an error points at the operation that failed`() {
        val broken = Binary(Operator.Divide, number("0"), number("0"), Span(4, 9))
        val evaluation = evaluator.evaluate(number("2") + (number("3") * broken)) as Evaluation.Failure

        assertEquals(EvaluationError(Reason.Undefined, Span(4, 9)), evaluation.error)
    }

    @Test
    fun `constants are exact enough to cancel`() {
        val pi = ConstantValue(Constant.Pi, nowhere)

        assertSame(number("0"), pi - pi)
        assertSame(quantity("360 degree"), number("2") * pi * quantity("1 radian"))
    }

    @Test
    fun `huge numbers are an error and not a long wait`() {
        val nine = number("9")

        listOf(
            number("1e999999999"),
            number("1e-999999999"),
            nine power (nine power nine),
            number("0.5") power number("99999999999"),
            number("10") power number("400.3"),
            number("10") power number("-400.3"),
            number("2") power number("20001"),
            number("-2") power number("123456789"),
            number("1.0000001") power number("1e12"),
        ).forEach { assertEquals(Reason.TooLarge, reason(it), it.toString()) }
        assertSame(number("1"), number("1") power number("99999999999"))
    }

    @Test
    fun `a plain number has no source`() {
        assertNull(amount(number("1") + number("2")).source)
        assertNull(amount(number("1")).target)
    }

    @Test
    fun `an amount is written if nothing has to be calculated`() {
        val written =
            listOf(
                quantity("5 foot"),
                quantity("-5 celsius"),
                -quantity("5 foot"),
                quantity("5 foot") + quantity("3 inch"),
                quantity("1 day") + quantity("2 hour") + quantity("3 minute"),
                quantity("60 mile/hour"),
                quantity("5 foot") into "meter",
            )
        val calculated =
            listOf(
                number("5"),
                quantity("5 kilometer") + quantity("3 kilometer"),
                quantity("3 inch") + quantity("5 foot"),
                quantity("1 kilogram") + quantity("3 pound"),
                quantity("5 foot") - quantity("3 inch"),
                quantity("5 foot") + (quantity("3 inch") + quantity("1 millimeter")),
                quantity("10 USD") + quantity("5 EUR"),
                number("2") * quantity("5 foot"),
            )

        written.forEach { assertTrue(amount(it).isWritten, it.toString()) }
        calculated.forEach { assertFalse(amount(it).isWritten, it.toString()) }
    }
}
