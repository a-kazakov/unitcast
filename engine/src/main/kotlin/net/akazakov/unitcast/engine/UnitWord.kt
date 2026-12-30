package net.akazakov.unitcast.engine

/** A unit that the user can type with one tap. */
public class UnitWord(
    /** Identifies the unit, like [ShownAnswer.key]. */
    public val key: String,
    /** The short name. */
    public val label: String,
    /** What to type: the short name, or the full one if the short one means another unit to this user. */
    public val text: String,
)
