package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.evaluator.direction
import net.akazakov.unitcast.evaluator.modulus
import net.akazakov.unitcast.evaluator.numberOf
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData

/**
 * A complex or infinite amount in one unit: the one that the query asks for, or that of the calculation. Other units
 * would not make infinity easier to imagine. A complex number without a unit is also shown in its polar form.
 */
internal fun unusualAnswers(amount: Amount, favourites: Map<String, Double>, conversion: Conversion): List<Answer> {
    val value = amount.value
    val unit = (candidateOf(amount.target) ?: candidateOf(amount.source)?.takeIf { isSimple(it.unit) })?.unit
        ?: usualUnitOf(amount, conversion)
    val number = if (unit == null) value else conversion.numberOf(value, unit)
    val polar = (value as? Scalar.Finite)?.takeIf { unit == null }?.let { polarForm(it, favourites, conversion) }
    return listOfNotNull(Answer.Unusual(number, unit), polar)
}

/** The member of the family without a prefix; `null` for a plain number. */
private fun usualUnitOf(amount: Amount, conversion: Conversion): UnitExpression? {
    if (amount.dimension.isNone) return null
    val members = Families.of(candidateOf(amount.source), amount.dimension)?.members.orEmpty()
        .filter { it.dimension == amount.dimension }
    val member = members.find { conversion.factorOf(it.unit) == Fraction.One } ?: members.firstOrNull()
    return member?.unit ?: UnitData.baseUnits(amount.dimension)
}

/** The angle is in the unit of angles that the user likes most. */
private fun polarForm(value: Scalar.Finite, favourites: Map<String, Double>, conversion: Conversion): Answer.Polar {
    val angles = UnitData.catalog.angles.all.map { Candidate(UnitData.expression(it.id)) }
    val family = checkNotNull(Families.of(angles.first(), angles.first().dimension)) { "no family has angles" }
    val liked = angles.filter { it.key in favourites }.maxByOrNull { favourites.getValue(it.key) }
    val unit = (liked ?: family.members.first()).unit
    return Answer.Polar(value.modulus(), value.direction() / checkNotNull(conversion.factorOf(unit)), unit)
}
