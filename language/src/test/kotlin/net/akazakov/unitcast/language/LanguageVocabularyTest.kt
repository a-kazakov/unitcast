package net.akazakov.unitcast.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanguageVocabularyTest {
    @Test
    fun `months, weekdays and places are names of the pack`() {
        val names = LanguageVocabulary.names

        assertTrue(names.containsAll(listOf("february", "feb", "tuesday", "tue", "Japan", "PST", "São Paulo")))
        assertEquals(emptyList<String>(), listOf("UTC", "GMT", "per", "one").filter { it in names })
    }
}
