package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.realOrNull
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitDefinition
import net.akazakov.unitcast.units.UnitLengths
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.Random

private const val PAIRS = 10_000
const val ANSWERS = 5
private val MAX_RATIO = Fraction.of(BigDecimal("1e12"))

/** A target of several units works for the units of every kind. The data gives the pairs, the same ones in each run. */
class SeveralUnitsTest {
    private val random = Random(20_261_230)
    private val units = UnitData.definitions.filter { it.unit == it.unit.usual }

    /** Units with a constant ratio, by what they measure. */
    private val kinds = units.filter { it.scale.shift.sign == 0 }
        .groupBy { listOf(it.unit.dimension, it.scale.currency, it.traits.turning) }.values.filter { it.size > 1 }

    /** The larger unit first. Beyond [MAX_RATIO] the number of the smaller one is rounded to six digits. */
    private val pairs: List<Pair<UnitDefinition, UnitDefinition>> = List(PAIRS) { index ->
        val kind = kinds[index % kinds.size]
        pick(kind) to pick(kind)
    }.filter { (one, other) ->
        val ratio = one.scale.factor / other.scale.factor
        ratio > Fraction.One && ratio < MAX_RATIO
    }.distinct()

    @Test
    fun `an amount in two units is a whole number of the larger one and a rest, whatever comes first`() {
        val wrong = pairs.flatMap { (larger, smaller) ->
            val amount = "${1 + random.nextInt(9)}.37 ${RealWorld.nameOf(larger.unit)}"
            listOf(larger to smaller, smaller to larger).mapNotNull { (first, second) ->
                val query = "$amount in ${RealWorld.nameOf(first.unit)} + ${RealWorld.nameOf(second.unit)}"
                problemWith(query, larger, smaller)?.let { "`$query` $it" }
            }
        }

        assertEquals(emptyList<String>(), wrong)
        assertTrue(kinds.size >= 20 && pairs.size > 500) { "${kinds.size} kinds, ${pairs.size} pairs" }
    }

    private fun problemWith(query: String, larger: UnitDefinition, smaller: UnitDefinition): String? {
        val response = CorpusEngine.answer(query) as? Response.Answered ?: return "has no answer"
        // Each other length of a unit without a fixed one is one more answer, but not every combination of two.
        val answer = response.answers.first().takeIf { response.answers.size == lengthsOf(larger, smaller) }
        val line = (CorpusEngine.answer(response.parsed.text) as? Response.Answered)?.answers?.first()?.text
        val expected = valueOf(query)
        val copied = answer?.let { valueOf(it.text) }
        // Two decimals.
        val limit = smaller.scale.factor * Fraction.of(1, 100)

        return when {
            answer?.kind != ShownAnswer.Kind.Combined -> "is ${response.answers}"
            answer.units.take(2) != listOf(larger.unit.id, smaller.unit.id) -> "uses ${answer.units}"
            line != answer.text -> "prints `${response.parsed.text}`, which is $line"
            answer.text.split(" ").any { it in clashes } -> null
            copied == null || expected == null -> "is `$answer`, which cannot be typed"
            (copied - expected).absolute() > limit -> "is `$answer`, which is another amount"
            else -> null
        }
    }

    /** All lengths of the only unit that has several, or the likely combinations of two such units. */
    private fun lengthsOf(vararg units: UnitDefinition): Int {
        val lengths = units.map { UnitLengths.allOf(it.unit).size }.filter { it > 1 }
        return if (lengths.size > 1) ANSWERS else lengths.singleOrNull() ?: 1
    }

    /** The value of an amount in the base units of its currency or its dimension. */
    private fun valueOf(text: String): Fraction? = (RealWorld.parse(text) as? ParseResult.Success)
        ?.let { RealWorld.evaluate(it.tree) as? Evaluation.Success }
        ?.let { (it.result as? Amount)?.value?.realOrNull() }

    @Test
    fun `units of two dimensions are incompatible`() {
        val wrong = List(200) { pick(units).unit to pick(units).unit }
            .filter { (one, other) -> one.dimension != other.dimension }
            // `degrees` alone go together with angles, and `US` with durations. Then a word is left over.
            .filterNot { (_, other) -> RealWorld.nameOf(other).substringBefore(' ') in listOf("degrees", "US") }
            .map { (one, other) ->
                "5 ${RealWorld.nameOf(one)} in ${RealWorld.nameOf(one)} + ${RealWorld.nameOf(other)}"
            }
            .filter { (RealWorld.parse(it) as? ParseResult.Failure)?.error?.reason != Reason.IncompatibleUnits }

        assertEquals(emptyList<String>(), wrong)
    }

    private fun <T> pick(options: List<T>): T = options[random.nextInt(options.size)]
}
