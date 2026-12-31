package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId

/**
 * The time zones with the names of the [active] languages and those of [WorldZones]. The parsed line and the answers
 * have the names of the [shown] language.
 */
internal class LocalZones(private val active: Map<String, LocalPlaces>, private val shown: LocalPlaces) : ZoneNames {
    override fun isBeginning(phrase: String): Boolean =
        active.values.any { it.isBeginning(phrase) } || WorldZones.isBeginning(phrase)

    override fun meaningsOf(phrase: String, languages: List<String>): List<NamedZone> {
        // The name in one of the languages means the best known place first, and then those with this English name.
        val local = languages.mapNotNull { active[it]?.englishNameOf(phrase) }.distinct()
            .mapNotNull { WorldZones.meaningsOf(it).firstOrNull() }
        return (local + WorldZones.meaningsOf(phrase)).distinctBy { it.name }
    }

    override fun languagesOf(phrase: String): Set<String> = if (WorldZones.meaningsOf(phrase).isEmpty()) {
        active.filterValues { it.englishNameOf(phrase) != null }.keys
    } else {
        emptySet()
    }

    override fun nameOf(zone: ZoneId): NamedZone = WorldZones.nameOf(zone)

    override fun textOf(name: String): String = shown.nameOf(name) ?: name
}
