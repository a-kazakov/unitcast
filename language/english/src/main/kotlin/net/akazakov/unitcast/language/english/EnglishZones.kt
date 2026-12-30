package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

/** English names of time zones: the curated ones, the places of the data file, and the time zone database. */
internal object EnglishZones : ZoneNames {
    private val regions = setOf("Africa", "America", "Asia", "Atlantic", "Australia", "Europe", "Pacific")

    /** The holiday is more common than the island; the island has an entry of its own. */
    private const val NOT_A_PLACE = "Easter"

    private val curated: List<Pair<String, NamedZone>> =
        curatedZones.flatMap { place ->
            val zone = NamedZone(ZoneId.of(place.zone), place.name)
            place.names.map { it.lowercase() to zone }
        }

    private val byPhrase: Map<String, NamedZone> = curated.toMap()

    /** The first name of a zone is the one for the zone of the user. */
    private val byId: Map<ZoneId, NamedZone> = curated.map { it.second }.reversed().associateBy { it.id }

    /** The identifiers that this device knows, in lower case. */
    private val identifiers: Map<String, String> by lazy {
        ZoneId.getAvailableZoneIds().associateBy { it.lowercase() }
    }

    /** The identifiers by the name of the city in them; the first one of a name counts. */
    private val cities: Map<String, String> by lazy {
        identifiers.values.sortedDescending().mapNotNull { id -> cityOf(id)?.let { it.lowercase() to id } }.toMap()
    }

    override fun meaningsOf(phrase: String): List<NamedZone> =
        placesOf(phrase).ifEmpty { listOfNotNull(zoneOf(phrase)?.let(::nameOf)) }

    private fun placesOf(phrase: String): List<NamedZone> {
        val key = phrase.lowercase()
        val places = Places.find(phrase).mapNotNull(::zoneOf)
        return if (places.size > 1) {
            places
        } else {
            val zone = byPhrase[key]
                ?: places.firstOrNull()
                ?: cities[key]?.let { NamedZone(ZoneId.of(it), checkNotNull(cityOf(it))) }
            listOfNotNull(zone)
        }
    }

    override fun isBeginning(phrase: String): Boolean {
        val beginning = "${phrase.lowercase()} "
        return byPhrase.keys.any { it.startsWith(beginning) } || Places.isBeginning(phrase) ||
            cities.keys.any { it.startsWith(beginning) }
    }

    override fun nameOf(zone: ZoneId): NamedZone {
        val offset = zone.normalized() as? ZoneOffset
        return byId[zone]
            ?: cityName(zone)
            ?: byPhrase["utc"].takeIf { offset == ZoneOffset.UTC }
            ?: byId.values.firstOrNull { it.id.rules == zone.rules && offset == null }
            ?: offset?.let { NamedZone(it, nameOf(it)) }
            ?: NamedZone(zone, zone.id)
    }

    /** The user knows where they are: for the city of their zone the short name is enough, whatever else has it. */
    private fun cityName(zone: ZoneId): NamedZone? {
        val city = cityOf(zone.id)
        val places = placesOf(city ?: zone.id)
        val place = places.firstOrNull()?.takeIf { it.id.rules == zone.rules }
        return if (places.size > 1 && city != null) place?.copy(name = city) else place
    }

    /** A place with a curated name has the form of it. */
    private fun zoneOf(place: Places.Meaning): NamedZone? =
        byPhrase[place.shownName.lowercase()] ?: zoneOf(place.zone)?.let { NamedZone(it, place.shownName) }

    /** An old device does not know the newest zones. */
    private fun zoneOf(identifier: String): ZoneId? = identifiers[identifier.lowercase()]?.let(ZoneId::of)

    /** The city in the [identifier] of a zone, or `null`. */
    private fun cityOf(identifier: String): String? = identifier.substringAfterLast('/').replace('_', ' ')
        .takeIf { identifier.substringBefore('/') in regions && it != NOT_A_PLACE }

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
