package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.units.UnitData

/** The first two columns of a family. The units of the third one belong to neither system. */
internal enum class System { Metric, Us }

/** A [unit] or set of a family with its [position] in its column and the [system] of this, if the data list it. */
internal class Place(val unit: Form, val position: Int?, val system: System? = null)

/** Units and sets of units for the same kind of thing in [columns]: metric, US and other ones, the usual ones first. */
internal class Family(
    /** Whether only units like the members belong to it, and not everything of their dimension. */
    val isSpecial: Boolean,
    private val columns: List<List<Form>>,
) {
    val members: List<Form> = columns.flatten()

    fun lists(key: String): Boolean = members.any { it.key == key }

    /** The system that lists the unit with this [key], or `null`. */
    fun systemOf(key: String): System? = System.entries.find { system -> columns[system.ordinal].any { it.key == key } }

    /**
     * Whether people measure this in the [unit]. A product or a quotient of units is only a step on the way if the
     * family has names for such amounts, but no unit that is built like it: C is read and not A·s, but m/min is, like
     * km/h. The dimension of a plain number says nothing: hours a day are no angle.
     */
    fun has(unit: Form): Boolean = lists(unit.key) || (!unit.dimension.isNone && isFor(unit) && isReadable(unit))

    private fun isFor(unit: Form) = Families.of(unit, unit.dimension) === this

    private fun isReadable(unit: Form) =
        unit.isSingle || members.none { it.isSingle } || members.any { it.isBuiltLike(unit) }

    /**
     * What could stand instead of the unit [old], which goes first: all members in the versions and with the local
     * units of this [request], and those of the [others] that people use for this.
     */
    fun placesFor(old: Form?, others: Collection<Form>, request: AnswerRequest): List<Place> {
        val listed = columns.flatMapIndexed { column, units ->
            val system = System.entries.getOrNull(column)
            val all = if (system != null) units else Families.withLocal(units, request.local)
            all.mapIndexed { position, unit -> Place(unit.inVersions(request.versions), position, system) }
        }
        val known = listed.map { it.unit.key }.toSet() + request.local
        val unlisted = (listOfNotNull(old) + others).distinctBy { it.key }.filter { it.key !in known && has(it) }
            .map { Place(it, position = null, Families.systemOf(it)) }
        return (listed + unlisted).sortedBy { it.unit.key != old?.key }
    }
}

/**
 * The keys of the units that people in this [region] use most, best first: what they start with, with the units that
 * are [local] there, and what this user has used, which counts as it does for answers. A used set says nothing more
 * than its units, which have been used with it. For [versions] see [AnswerRequest].
 */
public fun likelyUnits(
    region: String,
    local: Set<String> = emptySet(),
    uses: Map<String, Double> = emptyMap(),
    versions: Map<String, String> = emptyMap(),
): List<String> {
    val usual = Families.startersOf(region).map { Form(it).inVersions(versions) }
    val starters = Families.withLocal(usual, local).map { it.key }
    val used = Uses(uses.filterKeys { !Form(it).isSet })
    return (starters + used.forms.map { it.key }).distinct()
        .sortedByDescending { key -> Score.of(starters.indexOf(key).takeIf { it >= 0 }, used.of(Form(key))) }
}

/** The data files of this module, read once. */
internal object Families {
    private val all: List<Family> = readLines("families.txt").map { line ->
        val fields = line.split("|").map { it.trim() }
        Family(isSpecial = fields.first().endsWith('*'), fields.drop(1).map(::membersIn))
    }

    private val starters: List<Pair<List<String>, List<String>>> =
        readLines("starters.txt").map { line ->
            val (regions, units) = line.split("|").map { side -> side.split(",").map { it.trim() } }
            regions to units
        }

    private fun membersIn(column: String): List<Form> =
        column.split(",").filter { it.isNotBlank() }.map { Form(it.trim()) }

    val time: Family = all.first { family -> family.members.any { it.dimension == UnitData.clock.dimension } }

    fun isListed(key: String): Boolean = all.any { it.lists(key) }

    /** The family for a [unit], which may be unknown, of this [dimension]. The file explains the choice. */
    fun of(unit: Form?, dimension: Dimension): Family? {
        val related = all.filter { family -> family.members.any { it.dimension == dimension } }
        return all.find { unit != null && it.lists(unit.key) }
            ?: related.find { it.hasShapeOf(unit) }
            ?: related.find { !it.isSpecial }
    }

    /** The system of a [unit], or `null` if it has none. */
    fun systemOf(unit: Form): System? = of(unit, unit.dimension)?.systemOf(unit.key)

    private fun Family.hasShapeOf(unit: Form?): Boolean = members.any { member ->
        member.unit.factors.size == unit?.unit?.factors?.size &&
            (member.dimension == unit.dimension || member.dimension == unit.dimension.inverse())
    }

    /** The [listed] units and the [local] ones, each in the place of the first that measures the same. */
    fun withLocal(listed: List<Form>, local: Set<String>): List<Form> {
        val others = (local - listed.map { it.key }.toSet()).map { Form(it) }
            .filter { unit -> listed.any { it.dimension == unit.dimension } }
        return Score.localFirst(listed + others, { it.key in local }, { it.dimension })
    }

    fun startersOf(region: String): List<String> =
        starters.first { (regions) -> region in regions || "*" in regions }.second

    // An absolute path, so that it survives when R8 renames the class.
    private fun readLines(name: String): List<String> =
        checkNotNull(Families::class.java.getResource("/net/akazakov/unitcast/converter/$name")) { "missing $name" }
            .readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
}
