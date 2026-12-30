package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.MathFunction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CombinatoricsTest {
    @Test
    fun `factorials of whole numbers`() {
        assertSame(number("120"), Factorial(number("5"), nowhere))
        assertSame(number("1"), Factorial(number("0"), nowhere))
        assertEquals(Reason.OutOfDomain, reason(Factorial(number("2.5"), nowhere)))
        assertEquals(Reason.OutOfDomain, reason(Factorial(number("-1"), nowhere)))
        assertEquals(Reason.TooLarge, reason(Factorial(number("5000"), nowhere)))
    }

    @Test
    fun `several signs leave out numbers of a factorial`() {
        listOf(10 to 2 to "3840", 9 to 2 to "945", 0 to 2 to "1", 1 to 2 to "1", 10 to 3 to "280", 2 to 5 to "2")
            .forEach { (query, product) ->
                val (first, step) = query
                assertSame(number(product), Factorial(number("$first"), nowhere, step))
            }
        assertEquals(Reason.OutOfDomain, reason(Factorial(number("2.5"), nowhere, step = 2)))
        assertEquals(Reason.TooLarge, reason(Factorial(number("7000"), nowhere, step = 2)))
    }

    @Test
    fun `there is no way to choose more than there is`() {
        assertSame(number("0"), call(MathFunction.Combinations, number("3"), number("5")))
        assertSame(number("0"), call(MathFunction.Permutations, number("3"), number("5")))
    }

    @Test
    fun `large numbers need few steps if few are chosen`() {
        assertSame(number("499999500000"), call(MathFunction.Combinations, number("1000000"), number("2")))
        assertSame(number("1000000"), call(MathFunction.Combinations, number("1000000"), number("999999")))
        assertEquals(Reason.TooLarge, reason(call(MathFunction.Permutations, number("1000000"), number("5000"))))
    }
}
