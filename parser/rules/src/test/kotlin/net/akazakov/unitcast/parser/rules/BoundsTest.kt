package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.ParseResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

private const val SMALL_STACK = 512L * 1024

/** Unlimited work takes much longer than this, while a cold start on a busy machine is quicker. */
private const val LIMIT_SECONDS = 10L

/** The search is fast on every input, because its work is limited and not because the input is usually short. */
class BoundsTest {
    @Test
    fun `many ambiguous words`() {
        assertEquals("fine", outcomeOf(repeated("8 dax", 100, " + ")))
        assertEquals("fine", outcomeOf(repeated("8 dax", 100, " + ") + " in dollops"))
        assertEquals("fine", outcomeOf(repeated("8 dax", 100, " * ")))
        assertEquals("fine", outcomeOf(repeated("8 dax", 100, " / ")))
        assertEquals("fine", outcomeOf("maximum(" + repeated("8 dax", 100, ", ") + ")"))
        assertEquals("fine", outcomeOf("maximum(" + repeated("8 dax", 100, ", ") + ") in dollops"))
        assertEquals("fine", outcomeOf(repeated("8 dax / 3 dax * ", 40) + "2"))
    }

    @Test
    fun `the same ambiguous word many times`() {
        assertEquals("MissingOperator", outcomeOf("5" + repeated(" in", 120) + " 5"))
        assertEquals("fine", outcomeOf(repeated("in", 120, " ")))
        assertEquals("TooComplex", outcomeOf("5 " + repeated("dax", 120, "/")))
        assertEquals("fine", outcomeOf("5 " + repeated("dax", 15, "/")))
    }

    @Test
    fun `deep nesting`() {
        assertEquals("fine", outcomeOf(repeated("(", 30) + "8 dax" + repeated(")", 30)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 400)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 40) + "5" + repeated(")", 40)))
        assertEquals("TooComplex", outcomeOf("5 blips/" + repeated("(", 400)))
        assertEquals("TooComplex", outcomeOf(repeated("- ", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("2^", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("2^-", 300) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("absolute(", 200) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("between ", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("10% of ", 200) + "5"))
        assertEquals("fine", outcomeOf(repeated("10% of ", 30) + "5"))
    }

    @Test
    fun `chains of percent changes double the tree`() {
        assertEquals("fine", outcomeOf("80" + repeated(" - 10%", 8)))
        assertEquals("TooComplex", outcomeOf("80" + repeated(" - 10%", 40)))
        assertEquals("fine", outcomeOf(repeated("10% off ", 8) + "80"))
        assertEquals("TooComplex", outcomeOf(repeated("10% off ", 50) + "80"))
    }

    @Test
    fun `long chains`() {
        assertEquals("fine", outcomeOf(repeated("1", 500, "+")))
        assertEquals("TooComplex", outcomeOf(repeated("1", 501, "+")))
        assertEquals("fine", outcomeOf("9:00" + repeated(" + 1 zork", 300)))
        assertEquals("fine", outcomeOf(repeated("tri", 100, " by ") + " blips"))
        assertEquals("fine", outcomeOf("1" + repeated("!", 500)))
        assertEquals("TooComplex", outcomeOf("1" + repeated("!²", 260)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 15) + "1" + repeated(repeated("!²", 25) + ")", 15)))
        assertEquals("TooComplex", outcomeOf(repeated("a", 20_001)))
        assertEquals("UnknownWord", outcomeOf(repeated("q", 20_000)))
    }

    @Test
    fun `huge numbers`() {
        assertEquals("fine", outcomeOf(repeated("9", 19_000)))
        assertEquals("fine", outcomeOf("5 blips * 1e99999"))
        assertEquals("fine", outcomeOf(repeated("1e99999", 300, " * ") + " blips"))
        assertEquals("InvalidNumber", outcomeOf("1e100001"))
        assertEquals("InvalidNumber", outcomeOf("1e99999999999"))
        assertEquals("InvalidNumber", outcomeOf("5 blips^99999999999"))
        assertEquals("IncompatibleUnits", outcomeOf("(5 blips)^(" + repeated("1e99999", 300, " * ") + ")"))
    }

    private fun repeated(text: String, count: Int, separator: String = ""): String =
        List(count) { text }.joinToString(separator)

    /** Parses and prints on a small stack, as on a background thread of a phone. */
    private fun outcomeOf(text: String): String {
        val outcome = FutureTask { readOutcome(text) }
        Thread(null, outcome, "small stack", SMALL_STACK).start()
        return outcome.get(LIMIT_SECONDS, TimeUnit.SECONDS)
    }

    private fun readOutcome(text: String): String = when (val result = InventedWorld.parse(text)) {
        is ParseResult.Success -> InventedWorld.print(result.tree).let { "fine" }
        is ParseResult.Failure -> result.error.reason.toString()
    }
}
