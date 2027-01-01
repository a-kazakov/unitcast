package net.akazakov.unitcast.calculation

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class LocaleDataTest {
    @Test
    fun `numbers and dates follow the locale`() {
        val seen = listOf(Locale.US, Locale.UK, Locale.GERMANY, Locale.forLanguageTag("ar-EG")).map { locale ->
            with(localeDataOf(locale, is24Hour = false)) { "$region $decimalSeparator $groupSeparator $dateOrder" }
        }
        assertEquals(listOf("US . , MONTH_FIRST", "GB . , DAY_FIRST", "DE , . DAY_FIRST", "EG . , DAY_FIRST"), seen)
    }
}
