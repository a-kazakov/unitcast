package net.akazakov.unitcast.ui

import net.akazakov.unitcast.bindings.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShownTextTest {
    @Test
    fun `no line ends inside a date or a time`() {
        mapOf(
            "December 30, 2026, 2:09:31 pm Pacific" to "December_30,_2026, 2:09:31_pm Pacific",
            "(January 8, 2027, 2:15 am UTC − December 9, 2026)" to "(January_8,_2027, 2:15_am UTC − December_9,_2026)",
            "3 miles + 30, 14:05 Tokyo" to "3 miles + 30, 14:05_Tokyo",
            "1,234 miles → feet" to "1,234 miles → feet",
            "30. Dezember 2026, 14:15 UTC" to "30._Dezember_2026, 14:15_UTC",
            "30 de diciembre de 2026" to "30_de_diciembre_de_2026",
        ).forEach { (line, shown) -> assertEquals(shown, ShownText(line).text.replace('\u00a0', '_')) }
    }

    @Test
    fun `a Bulgarian date ends with the abbreviation of its year`() = assertEquals(
        "30_декември_2026_г., 14:15_Берлин",
        ShownText("30 декември 2026 г., 14:15 Берлин").text.replace('\u00a0', '_'),
    )

    @Test
    fun `the vowel signs of a Hindi month do not end its date`() = assertEquals(
        "30_दिसंबर_2026",
        ShownText("30 दिसंबर 2026").text.replace('\u00a0', '_'),
    )

    @Test
    fun `in a line from right to left, each word is on its own and a number keeps its signs`() {
        mapOf(
            "−5 كم" to "<−5> >كم",
            "180 GBP ÷ 2 كم" to "180 >GBP >÷ >2 >كم",
            "(1.5e21 + 3^2) م" to "(<1.5e21> >+ ><3^2>) >م",
            "-5 كم" to "<-5> >كم",
            // A name of several words stays together, but the parts of a formula do not.
            "11:00 م London, Ontario" to "11:00_>م >London, Ontario",
            "8 fl oz (US ounces) م" to "8 >fl oz >(US ounces) >م",
            "−5 km" to "−5 km",
            // A sign stays before its letters.
            "20 °C كم °+arcmin" to "20 ><°C >كم ><°+arcmin",
        ).forEach { (line, shown) ->
            val marked = ShownText(line).text.replace('\u200e', '<').replace('\u200f', '>').replace('\u00a0', '_')
            assertEquals(shown, marked)
        }
    }

    @Test
    fun `in a mirrored table, numbers and foreign names keep their own direction`() {
        fun mirrored(line: String, vararg numbers: String): String {
            val places = numbers.map { Span(line.indexOf(it), line.indexOf(it) + it.length) }
            return ShownText.mirrored(line, places).text.replace('\u200e', '<').replace('\u200f', '>')
        }
        assertEquals("><5<> ><ft<> ><9.29<> ><in<>", mirrored("5 ft 9.29 in", "5", "9.29"))
        assertEquals("><−3<>><°C<>", mirrored("−3°C", "−3"))
        assertEquals("><(1 + 2i)<> ><km<>", mirrored("(1 + 2i) km", "(1 + 2i)"))
        assertEquals("><33.81<> ><fl oz<>", mirrored("33.81 fl oz", "33.81"))
        assertEquals("><1.32<> ><gal (US gallons)<>", mirrored("1.32 gal (US gallons)", "1.32"))
        assertEquals("180 >كم", mirrored("180 كم", "180"))
    }

    @Test
    fun `the sign of a rounded number stands directly before it, and before the marks of its place`() {
        fun marked(text: ShownText) = text.text.replace('\u200e', '<').replace('\u200f', '>').replace('\u00a0', '_')
        assertEquals("≈16 ft 4.85 in", marked(ShownText("16 ft 4.85 in", 0)))
        assertEquals("in ≈1.51 days", marked(ShownText("in 1.51 days", 3)))
        assertEquals("≈<−5> >كم", marked(ShownText("−5 كم", 0)))
        val amount = ShownText.mirrored("3.79 L", listOf(Span(0, 4)), 0)
        assertEquals("≈><3.79<> ><L<>", marked(amount))
        assertEquals(Span(0, 1), amount.sign)
        assertEquals(Span(3, 7), amount.placeOf(Span(0, 4)))
        assertEquals(null, ShownText("5 km").sign)
    }

    @Test
    fun `a part of the line is found in the shown text`() {
        val line = "−5 كم + 3^2 م"
        val shown = ShownText(line)
        fun shownPart(part: String): String {
            val start = line.indexOf(part)
            val place = shown.placeOf(Span(start, start + part.length))
            return shown.text.substring(place.start, place.end)
        }
        listOf("−5", "كم", "+", "م").forEach { assertEquals(it, shownPart(it)) }
        assertEquals("3^2", shownPart("3^2"))
    }

    @Test
    fun `the words decide about the direction`() {
        listOf("20 USD ← ريال", "5 كم").forEach { assertTrue(it, it.isRightToLeft()) }
        listOf("", "5 − 3", "sqrt(4)", "5 キロ").forEach { assertFalse(it, it.isRightToLeft()) }
    }

    @Test
    fun `the mark inside a Hebrew abbreviation does not change its direction`() = assertTrue("ק״מ".isRightToLeft())
}
