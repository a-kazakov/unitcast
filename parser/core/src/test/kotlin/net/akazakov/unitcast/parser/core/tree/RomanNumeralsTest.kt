package net.akazakov.unitcast.parser.core.tree

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RomanNumeralsTest {
    @Test
    fun `every number has one numeral, and the numeral has this number`() {
        val texts = RomanNumerals.possible.map(RomanNumerals::textOf)

        assertEquals(RomanNumerals.possible.toList(), texts.map(RomanNumerals::numberOf))
        assertEquals(listOf("I", "IV", "XIV", "MMMCMXCIX"), listOf(1, 4, 14, 3999).map(RomanNumerals::textOf))
    }

    @Test
    fun `only the usual form in capital letters is a numeral`() {
        listOf("", "IIII", "VX", "IC", "MMMM", "xiv", "MIX2", "ABC").forEach {
            assertNull(
                RomanNumerals.numberOf(it),
                it,
            )
        }
    }
}
