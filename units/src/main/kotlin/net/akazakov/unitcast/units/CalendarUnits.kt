package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit

/** The units that the calendar counts in. No other module names a unit. */
public object CalendarUnits {
    public val month: CatalogUnit = UnitData.unit("month")
    public val day: CatalogUnit = UnitData.unit("day")
    public val hour: CatalogUnit = UnitData.unit("hour")
}
