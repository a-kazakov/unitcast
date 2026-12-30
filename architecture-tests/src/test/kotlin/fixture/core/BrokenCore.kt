package fixture.core

import fixture.rules.alpha.AlphaRule
import fixture.units.UnitTable
import java.io.File
import java.time.Instant

/** Breaks every rule for the parser core on purpose. */
internal class BrokenCore {
    fun knowsRule(): AlphaRule = AlphaRule()

    fun knowsUnits(): UnitTable = UnitTable()

    fun readsClock(): Instant = Instant.now()

    fun readsFile(path: String): String = File(path).readText()
}
