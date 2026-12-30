package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Response
import java.time.LocalDate

/** Answers a line of text. Safe to call from the main thread: it moves the work off it. */
fun interface Calculator {
    suspend fun calculate(text: String, picks: List<PickedReading>): Calculation
}

/** A [response] and the [ratesDate] of the exchange rates that it was calculated with. */
class Calculation(val response: Response, val ratesDate: LocalDate)
