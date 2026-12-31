package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.turning

/** Chooses the units for one [amount] of [size] base units, the result of the query of a [request]. */
internal class UnitChoice(
    private val conversion: Conversion,
    private val amount: Amount,
    private val size: Fraction,
    private val request: AnswerRequest,
) {
    private val scores = Scores(request.favourites)
    private val target = candidateOf(amount.target)

    /** The unit in which the evaluator gives the amount: its family and system are those the user thinks in. */
    private val reference = target ?: sourceOf(amount)
    private val source = reference.takeIf { target == null }
    private val family = Families.of(reference, amount.dimension)
    private val columns = family?.columns?.map { Families.withLocal(it, request.local) }
        ?: listOf(relativesOf(reference, request.local.map(UnitData::unit)))
    private val isFixed = family?.isFixed ?: true
    private val numbers = Numbers(conversion, amount, size, reference, family)

    /** Whether the user wants to know the result of a calculation, and not a unit for an amount. */
    private val isCalculated = !amount.isWritten

    /**
     * Whether it is unknown if the amount means turns. Five per second is 5 Hz, but not 5 rad/s, so it cannot be
     * shown as revolutions.
     */
    private val isGuess: (Candidate) -> Boolean = {
        reference?.unit?.turning() == null && it.unit.turning() == Turning.Angle
    }

    /** The answer in several units, unless the query asks for a form. */
    private val combined: CombinedChoice? =
        if (target != null) {
            null
        } else {
            CombinedChoice(
                amount,
                request,
                scores,
                conversion,
                sizeFor = { size * conversion.turnFactor(reference?.unit, it) },
                isOfKind = { Families.contains(family, it) && !isGuess(it) },
            )
        }

    /** Only the unit that the query asks for, or else the most useful ones. */
    fun answers(): List<Answer> {
        val units = target?.let(::listOf) ?: chosen()
        val answers = units.mapNotNull(numbers::answerIn)
        val main = answers.firstOrNull() ?: numbers.lastResort(source)
        val all = listOf(Answer.Quantity(main.amount, main.unit, numbers.stepIn(main.unit))) + answers.drop(1)
        val led = leading().map { it.key }
        return combined?.placedAmong(all) { if (it.key in led) Double.MAX_VALUE else useOf(it) } ?: all
    }

    /** The most useful units, best first. */
    private fun chosen(): List<Candidate> {
        val listed = listed()
        // There is no point in repeating a unit that the user has written, unless the number in it is new.
        val all = (leading() + liked(listed) + listed + numbers.unreadable(columns.flatten()).filterNot(isGuess))
            .filterNot { amount.isWritten && amount.parts.isEmpty() && it.key == source?.key }
            .distinctBy { it.key }
        return all.map { scores.withLengths(it, request.written) }
    }

    /**
     * The units of the query that suit the result of a calculation, the one that the user uses most first. If there is
     * no difference, the one that the evaluator suggests comes first.
     */
    private fun leading(): List<Candidate> {
        if (!isCalculated) return emptyList()
        // A rate between units of one kind, such as USD/EUR or h/week, says which of them the user wants.
        val (rates, others) = request.written.map(::Candidate).partition { it.isRateOfOneKind() }
        val converted = rates.flatMap { it.parts }.toSet() - source?.parts.orEmpty()
        val open = others.filter { unit -> unit.parts.none { it in converted } }
        val exchanged = source?.exchangedFor(open.flatMap { it.factorUnits }).orEmpty()
        return (listOfNotNull(source) + open.filter { it.dimension == amount.dimension } + exchanged)
            .filter { isGood(it) }.sortedByDescending { scores.of(it.parts) }
    }

    /**
     * Other units that the user uses, best first. The family does not list every one, for example not every currency:
     * a unit only has to be of its kind. A compound unit without a family has no usual alternatives, so its factors
     * change one by one.
     */
    private fun liked(listed: List<Candidate>): List<Candidate> {
        val exchanged = if (family == null) reference?.exchangedFor(scores.parts).orEmpty() else emptyList()
        val fitting = scores.units.filter {
            it.dimension == amount.dimension || it.dimension == amount.dimension.inverse()
        }
        return (exchanged + fitting).filter { Families.contains(family, it) && isReadable(it) && isUseful(it) }
            .filterNot(isGuess)
            .plus(listed)
            .filter { unit -> newPartsOf(unit).all(scores::isLiked) }
            .sortedByDescending(::useOf)
    }

    /**
     * How much the user uses a [unit]. A use of the set that is among the answers has counted for its units too, but
     * here they compete with it: otherwise a unit would always be used more.
     */
    private fun useOf(unit: Candidate): Double = scores.of(newPartsOf(unit)) - (combined?.usesWith(unit) ?: 0.0)

    /** What makes a [unit] different from the one of the query. The rest does not show what the user likes. */
    private fun newPartsOf(unit: Candidate): Set<String> =
        (unit.parts - reference?.parts.orEmpty()).ifEmpty { unit.parts }

    /** All units with an acceptable number, best first. */
    private fun listed(): List<Candidate> {
        val acceptable = columnsInOrder().map { column -> column.filter { numbers.isAcceptable(it) && !isGuess(it) } }
        return if (isFixed) {
            woven(acceptable)
        } else {
            val (good, other) = acceptable.map { it.partition(numbers::readsWell) }.unzip()
            woven(good) + woven(other)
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

    private fun isReadable(unit: Candidate): Boolean = family?.isReadable(unit) != false

    /** Whether a [unit] of the query makes a good main answer. */
    private fun isGood(unit: Candidate): Boolean = when {
        isGuess(unit) || !isReadable(unit) -> false
        isFixed -> unit === source || isUseful(unit)
        else -> isSimple(unit.unit) && numbers.readsWell(unit)
    }

    /**
     * Whether the number is worth showing to a user who likes the [unit]. In a compound unit, a price may be small, but
     * another unit of time or length has to make a good number.
     */
    private fun isUseful(unit: Candidate): Boolean =
        numbers.readsWell(unit) || (numbers.isAcceptable(unit) && (!isFixed || newPartsOf(unit).all(Families::isFixed)))
}

/** The first units of all columns, then the second ones and so on. */
private fun woven(columns: List<List<Candidate>>): List<Candidate> =
    (0 until columns.maxOf { it.size }).flatMap { row -> columns.mapNotNull { it.getOrNull(row) } }

/** The unit that the evaluator suggests. If it is a product with a short name, such as A·h, only the name is a unit. */
internal fun sourceOf(amount: Amount): Candidate? = candidateOf(amount.source)?.let { unit ->
    Families.of(unit, amount.dimension)?.namedLike(unit) ?: unit
}

internal fun candidateOf(form: Target?): Candidate? = (form as? Target.Unit)?.let { Candidate(it.expression) }

/** At most two factors, and none of them measures what another one measures too, as in kWh/day. */
internal fun isSimple(unit: UnitExpression): Boolean {
    val bases = unit.factors.flatMap { it.unit.dimension.exponents.keys }
    return unit.factors.size <= 2 && bases.distinct() == bases
}

/** The same compound unit with the [local] ones, in the other system, and with the units that are always useful. */
private fun relativesOf(unit: Candidate?, local: List<CatalogUnit>): List<Candidate> {
    val factors = unit?.unit?.factors ?: return emptyList()
    val swapped = factors.map { factor ->
        Families.partnerOf(factor.unit.id)?.let { factor.copy(unit = UnitData.unit(it)) } ?: factor
    }
    return unit.exchangedFor(local) + Candidate(UnitExpression(swapped)) + unit.exchangedFor(Families.fixed)
}

/** Whether two of the factors measure the same thing. */
private fun Candidate.isRateOfOneKind(): Boolean = factorUnits.distinctBy { it.dimension }.size < factorUnits.size

/** This unit with one of its factors exchanged for one of the [others] that measures the same thing. */
private fun Candidate.exchangedFor(others: List<CatalogUnit>): List<Candidate> =
    others.filter { it.id !in parts }.flatMap { other ->
        unit.factors.filter { Families.areAlike(it.unit, other) }.map { old ->
            Candidate(UnitExpression(unit.factors.map { if (it === old) it.copy(unit = other) else it }))
        }
    }
