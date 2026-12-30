package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/** Names of places and time zones. */
public interface ZoneNames {
    /** Every phrase that [find] knows, in lower case. */
    public val phrases: Set<String>

    /** The zone that a [phrase] in any case names. The result has the name that [nameOf] gives. */
    public fun find(phrase: String): NamedZone?

    /** The [zone], which may be a fixed offset, with the name for the parsed line. The parser has to understand it. */
    public fun nameOf(zone: ZoneId): NamedZone
}
