package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.UnitWord
import java.time.LocalDate

/** Answers a line of text. Safe to call from the main thread: it moves the work off it. */
fun interface Calculator {
    suspend fun calculate(text: String, picks: List<PickedReading>): Calculation
}

class Calculation(
    val response: Response,
    /** The date of the exchange rates that the [response] was calculated with. */
    val ratesDate: LocalDate,
    /** The date of the calculation where the user is. */
    val today: LocalDate,
    /** The units that may follow the text, best first; `null` if the text does not tell. */
    val units: List<UnitWord>?,
)
