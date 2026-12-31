package net.akazakov.unitcast.parser.core.catalog

/** The units of angles. A query may leave open which one it means, as in the sine of a plain number. */
public class AngleUnits(
    /** The usual one first. */
    public val all: List<CatalogUnit>,
    /** The one of them that constants like pi count. */
    public val circular: CatalogUnit,
    /** Whether an angle has the same number in both. */
    public val areSame: (CatalogUnit, CatalogUnit) -> Boolean = { one, other -> one == other },
) {
    init {
        require(circular in all) { "$circular is not among $all" }
    }
}
