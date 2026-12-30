package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class AssumptionsTest {
    private val sum = quantity("20 EUR") + quantity("10 USD")

    @Test
    fun `months, years, decades and centuries become days`() {
        assertBecomes(quantity("91.310625 day"), quantity("3 month"))
        assertBecomes(quantity("365.2425 day"), quantity("1 year"))
        assertBecomes(quantity("7304.85 day"), quantity("2 decade"))
        assertBecomes(quantity("36524.25 day"), quantity("1 century"))
        assertBecomes(
            quantity("2.5 USD/hour") * quantity("365.2425 day"),
            quantity("2.5 USD/hour") * quantity("1 year"),
        )
    }

    @Test
    fun `a divisor and a target keep the unit, but their name states the length`() {
        val rate = evaluator.withAverages(quantity("20 EUR/month")) as Quantity
        val target = evaluator.withAverages(quantity("1000 day") into "month") as Convert

        assertEquals(quantity("20 EUR/month"), rate)
        assertEquals("30.436875 only", lengthOf(rate.unit))
        assertEquals("30.436875 beside the name", lengthOf((target.target as Target.Unit).expression))
    }

    private fun lengthOf(unit: UnitExpression): String? = unit.factors.last().unit.statedLength
        ?.let { "${it.number.toPlainString()} ${if (it.isWholeName) "only" else "beside the name"}" }

    @Test
    fun `a division by the length of a unit is a division by the unit`() {
        val perYear = PerUnit(sum, per("year"), nowhere)

        assertBecomes(perYear, sum / quantity("1 year"))
        assertBecomes(perYear, sum / quantity("12 month"))
        assertBecomes(quantity("5 meter/year"), quantity("5 meter") / quantity("1 year"))
        assertBecomes(sum / quantity("730.485 day"), sum / quantity("2 year"))
    }

    @Test
    fun `months that are added to a date stay`() {
        val date = DateValue(LocalDate.parse("2027-01-31"), nowhere)
        val monthAndHalf = quantity("1 month") + quantity("15.2184375 day")

        assertBecomes(date + quantity("1 month"), date + quantity("1 month"))
        assertBecomes(date - quantity("2 year"), date - quantity("2 year"))
        assertBecomes(date + monthAndHalf, date + quantity("1.5 month"))
        assertEquals(point(date + quantity("1.5 month")).at, point(date + monthAndHalf).at)
    }

    @Test
    fun `everything else stays`() {
        val trees = listOf(number("5"), quantity("5 week"), quantity("5 mile/hour") into "kilometer/hour", percent("5"))

        trees.forEach { assertEquals(it, evaluator.withAverages(it)) }
    }

    @Test
    fun `the value stays the same`() {
        val trees = listOf(
            quantity("20 EUR/month") * quantity("3 month"),
            quantity("5 meter/year^2") * (quantity("1 year") power number("2")),
            sum / quantity("1 year"),
            call(MathFunction.SquareRoot, number("2")) * quantity("1 month"),
        )

        trees.forEach { assertSame(it, evaluator.withAverages(it)) }
    }

    @Test
    fun `a value for each unit`() {
        val units = per("day")

        assertSame(quantity("35 USD/day"), PerUnit(sum, units, nowhere))
        assertEquals("EUR/day", sourceOf(PerUnit(sum, units, nowhere)))
    }

    private fun per(unit: String) = UnitExpression(listOf(UnitFactor(UnitData.unit(unit), exponent = -1, nowhere)))

    private fun assertBecomes(expected: Node, tree: Node) {
        val stated = evaluator.withAverages(tree)
        assertTrue(stated.hasSameMeaningAs(expected)) { "$tree becomes $stated" }
    }
}
