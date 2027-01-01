package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val SECONDS_PER_MINUTE = 60

/**
 * A date or a moment for other programs. Like all copies, they come from the value and not from the text for the
 * screen. The digits are those of ASCII in every language, and the seconds are always there.
 */
internal fun copiesOf(answer: Answer.LocalTime): List<AnswerCopy> = if (answer.isDay) {
    listOf(AnswerCopy(AnswerCopy.Way.Iso, DateTimeFormatter.ISO_LOCAL_DATE.format(answer.at)))
} else {
    val moment = answer.at.toInstant()
    listOfNotNull(
        isoOf(answer.at)?.let { AnswerCopy(AnswerCopy.Way.Iso, it) },
        AnswerCopy(AnswerCopy.Way.IsoUtc, DateTimeFormatter.ISO_INSTANT.format(moment)),
        AnswerCopy(AnswerCopy.Way.Unix, "${moment.epochSecond}"),
    )
}

/** `null` if the offset has seconds, as those before the time zones do: the standard has no form for them. */
private fun isoOf(moment: ZonedDateTime): String? = if (moment.offset.totalSeconds % SECONDS_PER_MINUTE == 0) {
    DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(moment)
} else {
    null
}
