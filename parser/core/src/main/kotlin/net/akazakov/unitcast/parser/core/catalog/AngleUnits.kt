package net.akazakov.unitcast.parser.core.catalog

/** The units of angles that a query may leave open, as in the sine of a plain number. */
public class AngleUnits(
    /** The usual one first. */
    public val all: List<CatalogUnit>,
    /** The one of them that constants like pi count. */
    public val circular: CatalogUnit,
) {
    init {
        require(circular in all) { "$circular is not among $all" }
    }
}
