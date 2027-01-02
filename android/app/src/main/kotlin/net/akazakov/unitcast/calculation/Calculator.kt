package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.bindings.FormulaWords
import java.time.LocalDate

/** Answers a line of text. Safe to call from the main thread: it moves the work off it. */
fun interface Calculator {
    suspend fun calculate(text: String, picks: List<PickedReading>): Calculation
}

/** What a formula of a local model needs of the engine. */
interface FormulaReader {
    /** The spellings that the engine reads for the user. */
    suspend fun words(): FormulaWords

    /** The numbers, dates and times of the [formula] that its [phrase] does not have. */
    suspend fun foreignNumbers(phrase: String, formula: String): List<String>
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
