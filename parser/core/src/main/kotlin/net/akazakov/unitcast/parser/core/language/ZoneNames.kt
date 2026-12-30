package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/** Names of places and time zones. */
public interface ZoneNames {
    /** Whether more words have to follow for [phrase] to be a name that means something. */
    public fun isBeginning(phrase: String): Boolean

    /**
     * The zones of the places that a [phrase] in any case names, the best known first. Each has the name for the
     * parsed line, which means this place alone.
     */
    public fun meaningsOf(phrase: String): List<NamedZone>

    /** The [zone], which may be a fixed offset, with the name for the parsed line. The parser has to understand it. */
    public fun nameOf(zone: ZoneId): NamedZone
}
