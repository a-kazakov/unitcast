package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitLengths
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual

/** How often the user has used each unit and each set of units, which have these [keys][byKey]. */
internal class Uses(private val byKey: Map<String, Double>) {
    private val used: List<Pair<Form, Double>> = byKey.map { (key, uses) -> Form(key) to uses }

    /** A set counts for its units as well, but alone they have been used less often than the user has used them. */
    private val alone: Map<String, Double> = used.flatMap { (form, uses) ->
        val inSet = if (form.isSet) form.several.map { it.usual().key() to -uses } else emptyList()
        keysOf(form).map { it to uses } + inSet
    }.groupingBy { it.first }.fold(0.0) { sum, (_, uses) -> sum + uses }

    private val ofLengths: Map<CatalogUnit, Double> = used
        .flatMap { (form, uses) -> form.several.flatMap { it.factors }.map { it.unit to uses } }
        .groupingBy { it.first }.fold(0.0) { sum, (_, uses) -> sum + uses }

    /** All that the user has used, and the units that compound ones among them consist of. */
    val forms: List<Form> = (alone.keys + byKey.keys).map { Form(it) }

    /** A unit that no family lists has the average of its factors, so that one with more of them has no advantage. */
    fun of(unit: Form): Double = keysOf(unit).map { maxOf(0.0, alone[it] ?: 0.0) }.average()

    /** The [form] with the first lengths that its units have among the [written] ones, or else the most used ones. */
    fun withLengths(form: Form, written: List<UnitExpression>): Form {
        val all = written.flatMap { it.factors }.map { it.unit }
        fun lengthOf(unit: CatalogUnit) = all.find { it.usual == unit.usual }
            ?: UnitLengths.allOf(unit).maxBy { length -> ofLengths[length] ?: 0.0 }
        return Form(form.several.map { unit -> UnitExpression(unit.factors.map { it.copy(unit = lengthOf(it.unit)) }) })
    }

    /** A price for 100 g is one in grams: nobody measures anything else in units of 100 g. */
    private fun keysOf(unit: Form): List<String> {
        val isOne = unit.isSet || unit.isSingle || Families.isListed(unit.key)
        return if (isOne) listOf(unit.key) else unit.factorUnits.map { it.usual.single.id }
    }
}
