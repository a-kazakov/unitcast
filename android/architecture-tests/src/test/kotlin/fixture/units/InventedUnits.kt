package fixture.units

import net.akazakov.unitcast.parser.core.Vocabulary

/** Stands for the vocabulary of the unit data. */
internal object InventedUnits : Vocabulary {
    override val names: Set<String> = setOf("zorkmid", "zkm", "Second", "seconds", "point")
    override val symbols: Set<String> = setOf("bP", "q", "°Z", "q/bP", "in", "$", "m2")
}
