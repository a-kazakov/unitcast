package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.turning
import kotlin.math.abs

/** Numbers smaller than this are left out if the order of the units is fixed. */
private val fixedMinimum = Fraction.of(1, 10_000)

/** Numbers from the first up to the second are acceptable, but not good. */
private val ladderMinimum = Fraction.of(1, 10)
private val ladderMaximum = Fraction.of(1_000_000)

/** Chooses the units for one [amount]. */
internal class UnitChoice(private val conversion: Conversion, private val amount: Amount) {
    private val target = candidateOf(amount.target)
    private val source = candidateOf(amount.source)

    /** The unit in which the evaluator gives the amount: its family and system are those the user thinks in. */
    private val reference = target ?: source
    private val family = Families.of(reference, amount.dimension)
    private val columns = family?.columns ?: listOf(relativesOf(reference))
    private val isFixed = family?.isFixed ?: true
    private val limit = family?.limit ?: ladderMaximum

    /** Whether the user wants to know the result of a calculation, and not a unit for an amount. */
    private val isCalculated = !amount.isWritten

    /** Only the unit that the query asks for, or else the most useful ones. */
    fun answers(favourites: List<String>): List<Answer.Quantity> {
        if (target != null) return listOf(answerIn(target) ?: lastResort())
        val listed = listed().filterNot { isKnownToUser(it) }
        // The family does not list every unit, for example not every currency. A favourite only has to be of its kind.
        val favourite = favourites.map { Candidate(UnitData.expression(it)) }
            .filter { it.dimension == amount.dimension || it.dimension == amount.dimension.inverse() }
            .filter { Families.contains(family, it) && isAcceptable(it) && !isGuess(it) && !isKnownToUser(it) }
        val chosen = listOfNotNull(source.takeIf { isGoodSource() }) + favourite + listed
        return chosen.distinctBy { it.key }.mapNotNull(::answerIn).ifEmpty { listOf(lastResort()) }
    }

    /** All units with an acceptable number, best first. */
    private fun listed(): List<Candidate> {
        val acceptable = columnsInOrder().map { column -> column.filter { isAcceptable(it) && !isGuess(it) } }
        return if (isFixed) {
            woven(acceptable)
        } else {
            woven(acceptable.map { it.filter(::readsWell) }) + woven(acceptable.map { it.filterNot(::readsWell) })
        }
    }

    /** A calculation stays in the system of its units. For an amount, the other system is more useful. */
    private fun columnsInOrder(): List<List<Candidate>> {
        val own = family?.columnOf(reference?.key) ?: -1
        val order = when {
            isCalculated && own >= 0 -> listOf(own) + (columns.indices - own)
            own == 0 && columns.size > 1 -> listOf(1, 0) + columns.indices.drop(2)
            else -> columns.indices.toList()
        }
        return order.map(columns::get)
    }

    /**
     * Whether it is unknown if the amount means turns. Five per second is 5 Hz, but not 5 rad/s, so it cannot be
     * shown as revolutions.
     */
    private fun isGuess(unit: Candidate): Boolean =
        reference?.unit?.turning() == null && unit.unit.turning() == Turning.Angle

    /** There is no point in repeating a unit that the user has written. */
    private fun isKnownToUser(unit: Candidate): Boolean = amount.isWritten && unit.key == source?.key

    /** Whether the unit that a calculation suggests makes a good main answer. */
    private fun isGoodSource(): Boolean =
        source != null && isCalculated && (isFixed || (isSimple(source.unit) && readsWell(source)))

    private fun answerIn(unit: Candidate): Answer.Quantity? = numberIn(unit)?.let { Answer.Quantity(it, unit.unit) }

    /** The amount in this [unit], or `null` if there is no rate or if it is one divided by zero. */
    private fun numberIn(unit: Candidate): Fraction? {
        val factor = conversion.factorOf(unit.unit)
        val value = amount.value * conversion.turnFactor(reference?.unit, unit.unit)
        return when {
            factor == null -> null
            unit.dimension == amount.dimension -> (value - conversion.zeroOf(unit.unit)) / factor
            value.sign == 0 -> null
            else -> Fraction.One / value / factor
        }
    }

    private fun readsWell(unit: Candidate): Boolean {
        val number = numberIn(unit)?.absolute() ?: return false
        return number.sign == 0 || (number >= Fraction.One && number < limit)
    }

    private fun isAcceptable(unit: Candidate): Boolean {
        val number = numberIn(unit)?.absolute() ?: return false
        return when {
            number.sign == 0 -> true
            isFixed -> number >= fixedMinimum
            else -> number >= ladderMinimum && number < ladderMaximum
        }
    }

    /** For a number that no unit makes readable. */
    private fun lastResort(): Answer.Quantity {
        val closest = family?.members.orEmpty().mapNotNull(::answerIn).minByOrNull { distanceFromOne(it.amount) }
        val base by lazy { Candidate(UnitData.baseUnits(amount.dimension)) }
        return source?.let(::answerIn) ?: closest ?: checkNotNull(answerIn(base))
    }
}

/** The first units of all columns, then the second ones and so on. */
private fun woven(columns: List<List<Candidate>>): List<Candidate> =
    (0 until columns.maxOf { it.size }).flatMap { row -> columns.mapNotNull { it.getOrNull(row) } }

/** How many digits a number is away from 1, in either direction. */
private fun distanceFromOne(number: Fraction): Int = abs(number.numerator.bitLength() - number.denominator.bitLength())

private fun candidateOf(form: Target?): Candidate? = (form as? Target.Unit)?.let { Candidate(it.expression) }

/** At most two factors, and none of them measures what another one measures too, as in kWh/day. */
private fun isSimple(unit: UnitExpression): Boolean {
    val bases = unit.factors.flatMap { it.unit.dimension.exponents.keys }
    return unit.factors.size <= 2 && bases.distinct() == bases
}

/** The same compound unit in the other system and with other currencies. */
private fun relativesOf(unit: Candidate?): List<Candidate> {
    val factors = unit?.unit?.factors ?: return emptyList()
    val swapped = factors.map { factor ->
        Families.partnerOf(factor.unit.id)?.let { factor.copy(unit = UnitData.unit(it)) } ?: factor
    }
    val coin = factors.indexOfFirst { UnitData.definitionOf(it.unit).scale.currency != null }
    val exchanged = if (coin < 0) {
        emptyList()
    } else {
        Families.money.map { money ->
            factors.mapIndexed { index, factor ->
                if (index == coin) factor.copy(unit = money.unit.factors.single().unit) else factor
            }
        }
    }
    return (listOf(swapped) + exchanged).map { Candidate(UnitExpression(it)) }
}
