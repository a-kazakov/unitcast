package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/** Names of places and time zones. */
public interface ZoneNames {
    /** Whether more words have to follow for [phrase] to be a name that means something. */
    public fun isBeginning(phrase: String): Boolean

    /**
     * The zones of the places that a [phrase] in any case names, the best known first. Each has a name that means this
     * place alone and is the same in every language. The names in the [languages], which are codes, come before others,
     * those of the first one first.
     */
    public fun meaningsOf(phrase: String, languages: List<String>): List<NamedZone>

    /** The codes of the languages in which this [phrase] is a name for a place that others do not know. */
    public fun languagesOf(phrase: String): Set<String> = emptySet()

    /** The [zone], which may be a fixed offset, with its name. */
    public fun nameOf(zone: ZoneId): NamedZone

    /** How the parsed line writes the [name] of a zone. The parser has to understand it. */
    public fun textOf(name: String): String = name
}
