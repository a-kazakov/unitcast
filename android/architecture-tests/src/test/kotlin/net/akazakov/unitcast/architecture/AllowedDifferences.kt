package net.akazakov.unitcast.architecture

/**
 * A line of `core/data/test/differences.txt`, whose header explains the format. The engine tests compare their part of
 * the list in the same way, and check the form of all lines.
 */
private class AllowedDifference(
    private val row: String,
    private val pattern: Names,
    val shape: Names,
    private val things: Names,
    private val languages: Names,
) {
    private val fields =
        listOf<Pair<Names, (Case) -> String>>(
            pattern to { it.pattern },
            shape to { it.shape.orEmpty() },
            things to { it.thing },
            languages to { it.language },
        )

    fun covers(case: Case) = matches(case, shape)

    private fun matches(case: Case, vararg except: Names) =
        fields.all { (names, nameOf) -> names in except || nameOf(case) in names }

    /** The names that none of the [cases] needs, including those after `* -`. */
    fun unused(cases: List<Case>): List<String> = fields.flatMap { (names, nameOf) ->
        names.without(cases.filter { matches(it, names, shape) }.map(nameOf))
    } + listOfNotNull("the whole line".takeIf { cases.none(::covers) })

    override fun toString() = row
}

/** `*` is everything, `* -a -b` is everything else, and other names stand for themselves. */
private class Names(text: String) {
    private val exceptions = text.takeIf { it.startsWith("*") }?.split(" -")?.drop(1)
    private val names = exceptions ?: text.split("; ")

    operator fun contains(name: String) = (name in names) == (exceptions == null)

    fun without(used: List<String>) = names - used.toSet()
}

private fun allowedDifference(row: String): AllowedDifference? {
    val fields = row.split(" | ")
    if (fields.first() != "sources") return null
    require(fields.size == 6) { "Six fields are needed: $row" }
    val (pattern, shape, things, languages) = fields.subList(1, 5).map(::Names)
    return AllowedDifference(row, pattern, shape, things, languages)
}

/** The differences among the [cases] without a line in the [list], and the lines without a difference. */
internal fun differences(cases: List<Case>, list: String): List<String> {
    val lines = list.lines().mapNotNull(::allowedDifference)
    val stale = lines.flatMap { line -> line.unused(cases).map { "Remove `$it`, nothing needs it: $line" } }
    val wrong =
        cases.mapNotNull { case ->
            val covering = lines.filter { it.covers(case) }
            when {
                case.shape == null && covering.isEmpty() -> null

                case.shape == null -> "Change the list, ${case.thing} is like all others: ${covering.first()}"

                covering.isEmpty() ->
                    "New: sources | ${case.pattern} | ${case.shape} | ${case.thing} | ${case.language} | "

                covering.size == 1 && case.shape in covering.single().shape -> null

                else -> "Change the list, ${case.thing} is `${case.shape}`: $covering"
            }
        }
    return stale + wrong
}
