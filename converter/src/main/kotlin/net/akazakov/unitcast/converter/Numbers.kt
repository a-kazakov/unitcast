package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo

/** Smaller numbers than this go last if the order of the units is fixed. */
private val fixedMinimum = Fraction.of(1, 10_000)

/** Numbers from the first up to the second are acceptable, but not good. */
private val ladderMinimum = Fraction.of(1, 10)
private val ladderMaximum = Fraction.of(1_000_000)

/**
 * The number of one [amount] of [size] base units in every unit of its [family]. Its own unit is [reference], if there
 * is one.
 */
internal class Numbers(
    private val conversion: Conversion,
    private val amount: Amount,
    private val size: Fraction,
    private val reference: Candidate?,
    family: Family?,
) {
    private val isFixed = family?.isFixed ?: true
    private val limit = family?.limit ?: ladderMaximum

    fun answerIn(unit: Candidate): Answer.Quantity? = numberIn(unit)?.let { Answer.Quantity(it, unit.unit) }

    /** For an amount that has no unit but, possibly, its [source]. */
    fun lastResort(source: Candidate?): Answer.Quantity = source?.let(::answerIn)
        ?: checkNotNull(answerIn(Candidate(UnitData.baseUnits(amount.dimension))))

    /** One of the smallest part that the user has written, in this [unit]. */
    fun stepIn(unit: UnitExpression): Fraction? {
        val part = amount.parts.lastOrNull()?.let { conversion.factorOf(UnitData.expression(it.unit.id)) }
        val whole = conversion.factorOf(unit).takeIf { Candidate(unit).dimension == amount.dimension }
        return if (part == null || whole == null) null else part / whole
    }

    /** The amount in this [unit], or `null` if there is no rate or if it is one divided by zero. */
    private fun numberIn(unit: Candidate): Fraction? {
        val factor = conversion.factorOf(unit.unit)
        val value = size * conversion.turnFactor(reference?.unit, unit.unit)
        return when {
            factor == null -> null
            unit.dimension == amount.dimension -> (value - conversion.zeroOf(unit.unit)) / factor
            value.sign == 0 -> null
            else -> Fraction.One / value / factor
        }
    }

    /** Whether people like to read the number of this [unit]. */
    fun readsWell(unit: Candidate): Boolean {
        val number = numberIn(unit)?.absolute() ?: return false
        return number.sign == 0 || (number >= Fraction.One && number < limit)
    }

    /** Whether amounts are stored in this [unit]. */
    private fun isBase(unit: Candidate): Boolean =
        conversion.factorOf(unit.unit) == Fraction.One && conversion.zeroOf(unit.unit).sign == 0

    /** Those of the [units] whose numbers people can hardly read, the base unit first and then the best number. */
    fun unreadable(units: List<Candidate>): List<Candidate> {
        val distances = units.filterNot(::isAcceptable).mapNotNull { unit -> distance(unit)?.let { unit to it } }
        val (base, others) = distances.partition { (unit) -> isBase(unit) }
        return (base + others.sortedWith { one, other -> one.second.compareTo(other.second) }).map { it.first }
    }

    /** How many times the number is too small or too large. */
    private fun distance(unit: Candidate): Fraction? = numberIn(unit)?.absolute()?.let { number ->
        if (number < ladderMinimum) ladderMinimum / number else number / ladderMaximum
    }

    /** Whether people can read it. */
    fun isAcceptable(unit: Candidate): Boolean {
        val number = numberIn(unit)?.absolute() ?: return false
        return when {
            number.sign == 0 -> true
            isFixed -> number >= fixedMinimum
            else -> number >= ladderMinimum && number < ladderMaximum
        }
    }
}
