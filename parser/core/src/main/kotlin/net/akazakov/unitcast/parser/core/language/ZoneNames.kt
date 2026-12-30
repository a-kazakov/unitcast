package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/** Names of places and time zones. */
public interface ZoneNames {
    /** Whether more words have to follow for [phrase] to be a name that [find] knows. */
    public fun isBeginning(phrase: String): Boolean

    /** The zone that a [phrase] in any case names, with the name for the parsed line, which means the same clock. */
    public fun find(phrase: String): NamedZone?

    /** The [zone], which may be a fixed offset, with the name for the parsed line. The parser has to understand it. */
    public fun nameOf(zone: ZoneId): NamedZone
}
