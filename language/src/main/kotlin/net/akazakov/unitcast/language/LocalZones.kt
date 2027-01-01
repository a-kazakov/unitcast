package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * The time zones with the names of the [active] languages and those of [WorldZones]. The parsed line and the answers
 * have the names of the [shown] language.
 */
internal class LocalZones(private val active: Map<String, LocalPlaces>, private val shown: LocalPlaces) : ZoneNames {
    private val beginnings = LastResults { phrase: String ->
        active.values.any { it.isBeginning(phrase) } || WorldZones.isBeginning(phrase)
    }
    private val meanings = LastResults { (phrase, languages): Pair<String, List<String>> ->
        // The name in one of the languages means the best known place first, and then those with this English name.
        val local = languages.mapNotNull { active[it]?.englishNameOf(phrase) }.distinct()
            .mapNotNull { WorldZones.meaningsOf(it).firstOrNull() }
        (local + WorldZones.meaningsOf(phrase)).distinctBy { it.name }
    }
    private val languages = LastResults { phrase: String ->
        if (WorldZones.meaningsOf(phrase).isEmpty()) {
            active.filterValues { it.englishNameOf(phrase) != null }.keys
        } else {
            emptySet()
        }
    }

    override fun isBeginning(phrase: String): Boolean = beginnings[phrase]

    override fun meaningsOf(phrase: String, languages: List<String>): List<NamedZone> = meanings[phrase to languages]

    override fun languagesOf(phrase: String): Set<String> = languages[phrase]

    override fun nameOf(zone: ZoneId): NamedZone = WorldZones.nameOf(zone)

    override fun textOf(name: String): String = shown.nameOf(name) ?: name
}

/** Keeps what [find] has found for the last keys, because most words of a query come again with the next key press. */
private class LastResults<K : Any, V : Any>(private val find: (K) -> V) {
    private val values = ConcurrentHashMap<K, V>()

    operator fun get(key: K): V = values[key] ?: find(key).also {
        if (values.size >= MOST_RESULTS) values.clear()
        values[key] = it
    }
}

private const val MOST_RESULTS = 4096
