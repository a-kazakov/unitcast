package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.TinyLanguage
import net.akazakov.unitcast.parser.core.TinyWorld
import net.akazakov.unitcast.parser.core.blip
import net.akazakov.unitcast.parser.core.span
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class ParsedLinePrinterTest {
    private val printer = ParsedLinePrinter(TinyLanguage())
    private val five = NumberLiteral(BigDecimal(5), "5", span)
    private val away = NamedZone(ZoneOffset.ofHours(3), "far away")
    private val day = LocalDate.of(2026, 2, 3)

    @Test
    fun `dates and times have one form, without a fraction of a second`() {
        assertEquals("Moonb 3, 2026", print(DateValue(day, span)))
        assertEquals("Moonb 3, 2026, 12:05 early far away", print(Moment(day.atTime(0, 5), away, span)))
        assertEquals("12:00 late", print(TimeOfDay(LocalTime.NOON, zone = null, span)))
        assertEquals("1:02:03 late far away", print(time(13, 250_000_000), TinyWorld.commaLocale))
        assertEquals("5 stamp", print(Timestamp(five, span)))
    }

    @Test
    fun `a clock with 24 hours has no halves of the day`() {
        val locale = with(TinyWorld.locale) {
            LocaleData(region, decimalSeparator, groupSeparator, dateOrder, is24Hour = true)
        }

        assertEquals("Moonb 3, 2026, 0:05 far away", print(Moment(day.atTime(0, 5), away, span), locale))
        assertEquals("12:00", print(TimeOfDay(LocalTime.NOON, zone = null, span), locale))
        assertEquals("13:02:03 far away", print(time(13, 250_000_000), locale))
    }

    @Test
    fun `targets follow an arrow`() {
        val targets = listOf(Target.Zone(away), Target.Percent, Target.NumberBase(7), Target.Timestamp)

        assertEquals(
            listOf("5 → far away", "5 → %", "5 → base 7", "5 → stamp"),
            targets.map { print(Convert(five, it, span)) },
        )
    }

    @Test
    fun `numbers without digits of their own are written in full or with an exponent`() {
        assertEquals("1,250,000", print(NumberLiteral(BigDecimal("1.25e6"), written = null, span)))
        assertEquals("0,125", print(NumberLiteral(BigDecimal("0.1250"), written = null, span), TinyWorld.commaLocale))
        assertEquals("1e500", print(NumberLiteral(BigDecimal("1e500"), written = null, span)))
    }

    @Test
    fun `long numbers have groups of digits where a separator can be read`() {
        listOf(
            "9999" to "9999",
            "12345.6789" to "12,345.6789",
            "12345678 blips" to "12,345,678 blips",
            "1e30" to "1e30",
            "root(12345678)" to "root(12345678)",
            "biggest(10000; 5)" to "biggest(10000, 5)",
        ).forEach { (text, line) ->
            assertEquals(line, TinyWorld.read(text))
            assertEquals(line, TinyWorld.read(line))
        }
        assertEquals("12.345.678,5", TinyWorld.read("12345678,5", TinyWorld.commaLocale))
    }

    @Test
    fun `parentheses keep the tree`() {
        val sum = Binary(Operator.Add, five, five, span)

        assertEquals("(5 + 5) ÷ (5 + 5)", print(Binary(Operator.Divide, sum, sum, span)))
        assertEquals("5 − (5 + 5)", print(Binary(Operator.Subtract, five, sum, span)))
        assertEquals("(5 + 5)%", print(Percent(sum, span)))
        assertEquals("(5 + 5) blips", print(Quantity(sum, UnitExpression(listOf(UnitFactor(blip, 1, span))), span)))
    }

    @Test
    fun `segments connect the line with the query`() {
        val query = "¤5+3 blips"
        val line = printer.print(TinyWorld.treeOf(query), TinyWorld.locale)
        val sources = line.segments.map { it.printed.of(line.text) to it.source.of(query) }

        assertEquals("5 blips + 3 blips", line.text)
        assertEquals(listOf("5" to "5", "blips" to "¤", "3" to "3", "blips" to "blips"), sources)
    }

    private fun Span.of(text: String): String = text.substring(start, end)

    private fun time(hour: Int, nano: Int) = TimeOfDay(LocalTime.of(hour, 2, 3, nano), away, span)

    private fun print(tree: Node, locale: LocaleData = TinyWorld.locale): String = printer.print(tree, locale).text
}
