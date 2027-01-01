package net.akazakov.unitcast.calculation

/** The picks whose words the user has not touched by changing [before] to [after], at their new places. */
internal fun List<PickedReading>.keptAfterEdit(before: String, after: String): List<PickedReading> {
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
