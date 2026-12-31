package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.TinyWorld
import net.akazakov.unitcast.parser.core.blip
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.lapse
import net.akazakov.unitcast.parser.core.span
import net.akazakov.unitcast.parser.core.stretch
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.zork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

class AlgebraTest {
    private val here = NamedZone(ZoneOffset.UTC, "here")
    private val moments = MomentAlgebra(Instant.parse("2026-12-30T21:00:00Z").atZone(here.id), here, zork)
    private val algebra = Algebra(
        moments,
        OpenAngles(
            TinyWorld.catalog.angles,
            circular = emptySet(),
            choices = emptyList(),
            seen = emptyList(),
            Priorities(emptyList(), region = ""),
        ),
    )
    private val two = Operand.number(BigDecimal(2), span)
    private val tenth = Operand(Percent(two.node, span), ValueType.Percent)
    private val blips = quantity(blip to 1)
    private val zorks = quantity(zork to 1)
    private val pace = quantity(blip to 1, zork to -1)
    private val morning = timeOf(8)
    private val evening = timeOf(20)

    @Test
    fun `only equal dimensions add up`() {
        assertEquals(blips.type, typeOf(algebra.add(blips, blips)))
        assertEquals(ValueType.Percent, typeOf(algebra.add(tenth, tenth)))
        assertEquals(ValueType.Number, typeOf(algebra.add(tenth, two)))
        assertIncompatible(algebra.add(blips, zorks))
        assertIncompatible(algebra.subtract(blips, two))
    }

    @Test
    fun `dimensions cancel across a product`() {
        assertEquals(blips.type, typeOf(algebra.multiply(pace, zorks)))
        assertEquals(ValueType.Kind.Number, typeOf(algebra.divide(blips, blips)).kind)
        assertEquals(pace.type, typeOf(algebra.divide(blips, zorks)))
        assertEquals(stretch * stretch, typeOf(algebra.power(blips, two)).dimension)
        assertIncompatible(algebra.power(two, blips))
        assertIncompatible(algebra.multiply(morning, two))
    }

    @Test
    fun `a rate of equal dimensions stays a rate`() {
        val slope = quantity(blip to 1, blip to -1)

        assertFalse(slope.type.isPlain)
        assertEquals(listOf(stretch), slope.type.denominators)
        assertEquals(blips.type, typeOf(algebra.multiply(slope, blips)))
    }

    @Test
    fun `a quotient keeps its denominator even if it cancels`() {
        val ratio = (algebra.divide(blips, blips) as Outcome.Accepted).operand
        val longer = (algebra.divide(ratio, zorks) as Outcome.Accepted).operand

        assertTrue(algebra.cancels(ratio, blips))
        assertTrue(algebra.cancels(longer, blips))
        assertEquals(blips.type, typeOf(algebra.multiply(ratio, blips)))
        assertEquals(ValueType.Number, typeOf(algebra.power(ratio, two)))
        // A rate on the right side is not one denominator.
        assertEquals(ValueType.Number, typeOf(algebra.divide(pace, pace)))
    }

    @Test
    fun `a word multiplies if it cancels a written denominator`() {
        assertTrue(algebra.cancels(pace, zorks))
        assertFalse(algebra.cancels(pace, blips))
        assertEquals(Operator.Multiply, operatorOf(algebra.cancelOrDivide(pace, zorks)))
        assertEquals(Operator.Divide, operatorOf(algebra.cancelOrDivide(blips, zorks)))
        assertIncompatible(algebra.cancelOrDivide(blips, two))
    }

    @Test
    fun `a percentage changes a value by a fraction of it`() {
        val changed = (algebra.change(blips, tenth, Operator.Subtract) as Outcome.Accepted).operand

        assertEquals(blips.type, changed.type)
        assertEquals(blips.node, ((changed.node as Binary).right as Binary).right)
        assertEquals(
            tenth.node,
            ((algebra.change(tenth, tenth, Operator.Add) as Outcome.Accepted).operand.node as Binary).right,
        )
        assertThrows<IllegalArgumentException> { algebra.change(blips, tenth, Operator.Multiply) }
    }

    @Test
    fun `only a duration moves a moment`() {
        assertEquals(ValueType.Moment, typeOf(algebra.add(morning, zorks)))
        assertEquals(ValueType.Moment, typeOf(algebra.add(zorks, morning)))
        assertEquals(ValueType.Moment, typeOf(algebra.subtract(morning, zorks)))
        assertEquals(zorks.type, typeOf(algebra.subtract(evening, morning)))
        assertIncompatible(algebra.subtract(zorks, morning))
        assertIncompatible(algebra.add(morning, evening))
        assertIncompatible(algebra.add(morning, blips))
        assertIncompatible(algebra.negate(morning, span))
    }

    @Test
    fun `an interval over midnight ends on the next day`() {
        val night = (moments.interval(evening, morning) as Outcome.Accepted).operand.node as Binary
        val day = (moments.interval(morning, evening) as Outcome.Accepted).operand.node as Binary

        assertEquals(listOf(31, 30), listOf(night.left, night.right).map { (it as Moment).dateTime.dayOfMonth })
        assertTrue(day.left is TimeOfDay)
        assertIncompatible(moments.interval(morning, zorks))
    }

    private fun quantity(vararg factors: Pair<CatalogUnit, Int>): Operand {
        val unit = UnitExpression(factors.map { (unit, exponent) -> UnitFactor(unit, exponent, span) })
        return Operand(Quantity(two.node, unit, span), unit.valueType())
    }

    private fun timeOf(hour: Int) = Operand(TimeOfDay(LocalTime.of(hour, 0), zone = null, span), ValueType.TimeOfDay)

    private fun typeOf(outcome: Outcome): ValueType = (outcome as Outcome.Accepted).operand.type

    private fun operatorOf(outcome: Outcome): Operator = ((outcome as Outcome.Accepted).operand.node as Binary).operator

    private fun assertIncompatible(outcome: Outcome) {
        assertEquals(Reason.IncompatibleUnits, (outcome as Outcome.Rejected).reason)
    }
}
