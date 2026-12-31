package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.catalog.UnitReading
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Compares the English spellings that mean several units with the list in `collisions.txt`, where a person has read
 * each of them. A new line in the data that takes the name of another unit by accident fails here.
 */
class UnitCollisionTest {
    private val spellings = LanguageSet(listOf("en"), shown = "en").spellings

    @Test
    fun `only the listed spellings have several readings`() {
        val collisions = spellings.groupBy { it.text }
            .mapValues { (_, spellings) -> spellings.map { nameOf(it.reading) }.distinct() }
            .filterValues { it.size > 1 }
            .map { (text, readings) -> "$text: ${readings.joinToString(", ")}" }
            .sorted()

        assertEquals(listed("collisions.txt").joinToString("\n"), collisions.joinToString("\n"))
    }

    /** A spelling that ignores case also collides with one that differs from it only in case. */
    @Test
    fun `only the listed spellings differ from another one in nothing but case`() {
        val collisions = spellings.groupBy { it.text.lowercase() }.values
            .filter { group -> group.any { !it.caseSensitive } && group.map { it.text }.distinct().size > 1 }
            .filter { group -> group.map { it.reading }.distinct().size > 1 }
            .map { group -> group.map { "${it.text} = ${nameOf(it.reading)}" }.distinct().joinToString(", ") }
            .sorted()

        assertEquals(listed("case-collisions.txt").joinToString("\n"), collisions.joinToString("\n"))
    }

    /** All lengths of a unit without a fixed one share its names, which is no accident. */
    private fun nameOf(reading: UnitReading): String {
        val factors = reading.factors.joinToString("*") { (unit, exponent) ->
            if (exponent == 1) unit.usual.id else "${unit.usual.id}^$exponent"
        }
        return if (reading.count.toInt() == 1) factors else "${reading.count} $factors"
    }

    private fun listed(name: String): List<String> =
        checkNotNull(UnitCollisionTest::class.java.getResource("/$name")).readText().lines().filter {
            it.isNotBlank() &&
                !it.startsWith(
                    "#",
                )
        }
}
