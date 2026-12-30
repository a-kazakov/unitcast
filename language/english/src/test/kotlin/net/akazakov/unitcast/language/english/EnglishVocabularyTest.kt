package net.akazakov.unitcast.language.english

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EnglishVocabularyTest {
    @Test
    fun `months, weekdays and places are names of the pack`() {
        val names = EnglishVocabulary.names

        assertTrue(names.containsAll(listOf("february", "feb", "tuesday", "tue", "Japan", "PST", "São Paulo")))
        assertEquals(emptyList<String>(), listOf("UTC", "GMT", "per", "one").filter { it in names })
    }
}
