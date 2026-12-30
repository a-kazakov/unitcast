package net.akazakov.unitcast.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UnbrokenTextTest {
    @Test
    fun `no line ends inside a date or a time`() {
        mapOf(
            "December 30, 2026, 2:09:31 pm Pacific" to "December_30,_2026, 2:09:31_pm Pacific",
            "(January 8, 2027, 2:15 am UTC − December 9, 2026)" to "(January_8,_2027, 2:15_am UTC − December_9,_2026)",
            "3 miles + 30, 14:05 Tokyo" to "3 miles + 30, 14:05_Tokyo",
            "1,234 miles → feet" to "1,234 miles → feet",
        ).forEach { (text, shown) -> assertEquals(shown, text.unbroken().replace('\u00a0', '_')) }
    }
}
