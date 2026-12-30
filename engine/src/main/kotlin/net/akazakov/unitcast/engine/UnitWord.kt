package net.akazakov.unitcast.engine

/** A unit that the user can type with one tap. */
public class UnitWord(
    /** Identifies the unit, like [ShownAnswer.key]. */
    public val key: String,
    /** What to show and to type: the short name, or a longer one where the short one would mean something else. */
    public val text: String,
)
