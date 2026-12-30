package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/**
 * The time zones with the names of the [active] languages and those of [WorldZones]. The parsed line and the answers
 * have the names of the [shown] language.
 */
internal class LocalZones(private val active: List<LocalPlaces>, private val shown: LocalPlaces) : ZoneNames {
    override fun isBeginning(phrase: String): Boolean =
        active.any { it.isBeginning(phrase) } || WorldZones.isBeginning(phrase)

    override fun meaningsOf(phrase: String): List<NamedZone> {
        val english = active.firstNotNullOfOrNull { it.englishNameOf(phrase) }
        // The name in one of the languages means the best known place first, and then those with this English name.
        val local = english?.let(WorldZones::meaningsOf).orEmpty().take(1)
        return (local + WorldZones.meaningsOf(phrase)).distinctBy { it.name }
    }

    override fun nameOf(zone: ZoneId): NamedZone = WorldZones.nameOf(zone)

    override fun textOf(name: String): String = shown.nameOf(name) ?: name
}
