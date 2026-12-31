package net.akazakov.unitcast.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LanguagesTest {
    @Test
    fun `every supported code is its own language`() {
        assertEquals("en", supportedLanguages().first())
        supportedLanguages().forEach { assertEquals(it, languageOf(it)) }
    }

    @Test
    fun `a script or a region does not change the language`() {
        assertEquals("en", languageOf("en-GB"))
        assertNull(languageOf("tlh"))
    }

    @Test
    fun `Android has older codes for some languages`() {
        assertEquals(listOf("id", "zh"), listOf("in-ID", "yue-Hant-HK").map(::languageOf))
    }

    @Test
    fun `an unknown language is ignored, and without a known one there is English`() {
        assertEquals(listOf("en"), knownLanguages(listOf("tlh", "en")))
        assertEquals(listOf("en"), knownLanguages(emptyList()))
    }
}
