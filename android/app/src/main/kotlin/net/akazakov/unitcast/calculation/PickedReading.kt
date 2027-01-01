package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.bindings.Span

/** The meaning that the user has picked for the word at [start]..[end], in a form that can be stored. */
data class PickedReading(
    val start: Int,
    val end: Int,
    val reading: String,
    /** The user has only seen this meaning. It goes first among those that fit, but it forces nothing. */
    val isDefault: Boolean = false,
) {
    /** One line without tabs. */
    fun encoded(): String = "$start:$end:$reading" + if (isDefault) DEFAULT else ""

    companion object {
        private const val DEFAULT = ":default"

        fun of(span: Span, reading: String, isDefault: Boolean = false): PickedReading =
            PickedReading(span.start, span.end, reading, isDefault)

        fun decoded(text: String): PickedReading? {
            val parts = text.removeSuffix(DEFAULT).split(':', limit = 3)
            val start = parts[0].toIntOrNull()
            val end = parts.getOrNull(1)?.toIntOrNull()
            if (start == null || end == null || parts.size < 3) return null
            return PickedReading(start, end, parts[2], text.endsWith(DEFAULT))
        }
    }
}

/** The picks whose words the user has not touched by changing [before] to [after], at their new places. */
fun List<PickedReading>.keptAfterEdit(before: String, after: String): List<PickedReading> {
    val sameStart = before.commonPrefixWith(after).length
    val sameEnd = before.drop(sameStart).commonSuffixWith(after.drop(sameStart)).length
    val shift = after.length - before.length
    return mapNotNull { pick ->
        when {
            pick.end <= sameStart -> pick
            pick.start >= before.length - sameEnd -> pick.copy(start = pick.start + shift, end = pick.end + shift)
            else -> null
        }
    }
}
