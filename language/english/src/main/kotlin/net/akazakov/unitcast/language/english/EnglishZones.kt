package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

/** English names of time zones: the usual abbreviations, countries, and the cities of the time zone database. */
internal object EnglishZones : ZoneNames {
    private val regions = setOf("Africa", "America", "Asia", "Atlantic", "Australia", "Europe", "Pacific")

    /** The holiday is more common than the island; the island has an entry of its own. */
    private const val NOT_A_PLACE = "Easter"

    private val zones: List<ZoneId> = ZoneId.getAvailableZoneIds().sorted().map(ZoneId::of)

    private val cities: List<Pair<String, NamedZone>> =
        zones.filter { it.id.substringBefore('/') in regions }
            .map { it to it.id.substringAfterLast('/').replace('_', ' ') }
            .filter { (_, name) -> name != NOT_A_PLACE }
            .map { (zone, name) -> name to NamedZone(zone, name) }

    private val named: List<Pair<String, NamedZone>> =
        curatedZones.flatMap { place ->
            val zone = NamedZone(ZoneId.of(place.zone), place.name)
            place.names.map { it to zone }
        }

    /** The first entry for a phrase counts, so the curated names win over the names of cities. */
    private val byPhrase: Map<String, NamedZone> =
        HashMap<String, NamedZone>().apply {
            for ((phrase, zone) in named + cities) putIfAbsent(phrase.lowercase(), zone)
        }

    private val byId: Map<ZoneId, NamedZone> =
        HashMap<ZoneId, NamedZone>().apply {
            for ((phrase, zone) in named + cities) {
                if (byPhrase[phrase.lowercase()] == zone) putIfAbsent(zone.id, zone)
            }
        }

    /** Zones without a name of their own, such as old identifiers, by the identifier in lower case. */
    private val unnamed: Map<String, ZoneId> = zones.filter { it !in byId }.associateBy { it.id.lowercase() }

    override val phrases: Set<String> = byPhrase.keys + unnamed.keys

    override fun find(phrase: String): NamedZone? {
        val key = phrase.lowercase()
        return byPhrase[key] ?: unnamed[key]?.let(::nameOf)
    }

    override fun nameOf(zone: ZoneId): NamedZone {
        val offset = zone.normalized() as? ZoneOffset
        return byId[zone]
            ?: byId.values.firstOrNull { it.id.rules == zone.rules && offset == null }
            ?: offset?.let { NamedZone(it, nameOf(it)) }
            ?: NamedZone(zone, zone.id)
    }

    private fun nameOf(offset: ZoneOffset): String {
        val minutes = abs(offset.totalSeconds) / SECONDS_IN_MINUTE
        val sign = if (offset.totalSeconds < 0) '-' else '+'
        val (hour, minute) = listOf(minutes / MINUTES_IN_HOUR, minutes % MINUTES_IN_HOUR).map { twoDigits(it) }
        return "UTC$sign$hour:$minute"
    }

    private fun twoDigits(number: Int): String = number.toString().padStart(2, '0')

    private const val SECONDS_IN_MINUTE = 60
    private const val MINUTES_IN_HOUR = 60
}

/** A [zone] with the name that the parsed line shows and other names for it. */
internal class Place(val zone: String, val name: String, vararg otherNames: String) {
    /** The [name] and the others. */
    val names: List<String> = listOf(name) + otherNames
}
