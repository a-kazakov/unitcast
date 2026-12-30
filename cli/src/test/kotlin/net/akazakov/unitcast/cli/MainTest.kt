package net.akazakov.unitcast.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MainTest {
    private val printed = mutableListOf<String>()

    @Test
    fun `an answer has the parsed line, the readings and the options`() {
        val code = run(listOf("--at=2026-12-30T05:36:00Z", "--zone=UTC", "--count=2", "5 km + 0 km"), printed::add)

        assertEquals(0, code)
        assertEquals(listOf("parsed  5 kilometers + 0 kilometers", "answer  5 km", "        3.11 mi"), printed)
    }

    @Test
    fun `an error points at its place`() {
        assertEquals(1, run(listOf("5", "kilometters"), printed::add))
        assertEquals(
            listOf("error   UnknownWord", "        5 kilometters", "          ^^^^^^^^^^^"),
            printed,
        )
    }
}
