package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The same score orders the answers for every kind of unit: none of them has a fixed place. */
class AnswerScoreTest {
    private val rates = ExchangeRates(LocalDate.EPOCH, UnitData.currencies.associateWith { BigDecimal(2) })
    private val converter = Converter(rates)
    private val conversion = Conversion(rates)

    /** An amount in one unit, and another unit or set in which people say it. */
    private class Pair(val written: Form, val used: Form)

    private val pairs: List<Pair> = UnitData.definitions.map { Form(it.unit) }.flatMap { written ->
        Families.of(written, written.dimension)?.members.orEmpty()
            .filter { it.key != written.key && it.dimension == written.dimension }.map { Pair(written, it) }
    }

    @Test
    fun `every unit comes first for somebody who uses it enough`() {
        val wrong = pairs.map { it to firstAnswer(it, uses = 100.0) }.filter { (pair, first) -> first != pair.used.key }

        assertEquals("", wrong.joinToString { (pair, first) -> "${pair.written.key} as ${pair.used.key}: $first" })
        assertTrue(pairs.size >= 500) { "only ${pairs.size} pairs" }
        assertTrue(pairs.any { it.used.isSet } && pairs.any { it.used.hasFreeRatio })
    }

    /** What comes first if the amount is 5.5 of the unit that this user has used repeatedly. */
    private fun firstAnswer(pair: Pair, uses: Double): String {
        val size = Fraction.of(BigDecimal("5.5")) * checkNotNull(conversion.factorOf(pair.used.unit))
        val value = Scalar.Finite(size + conversion.zeroOf(pair.used.unit))
        val amount = Amount(value, pair.written.dimension, Target.Unit(pair.written.unit), null, isWritten = true)
        val here = NamedZone(ZoneId.of("UTC"), "UTC")
        val request = AnswerRequest(1, mapOf(pair.used.key to uses), listOf(pair.written.unit), Instant.EPOCH, here)
        return when (val answer = converter.answersTo(amount, request).first()) {
            is Answer.Quantity -> answer.unit.usual().key()
            is Answer.Combined -> pair.used.key.takeIf { answer.parts.first().unit.key() == pair.used.unit.key() }
            else -> null
        } ?: "another kind of answer"
    }
}
