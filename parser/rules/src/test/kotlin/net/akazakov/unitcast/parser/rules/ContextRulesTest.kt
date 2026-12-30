package net.akazakov.unitcast.parser.rules

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ContextRulesTest {
    @Test
    fun `rule identifiers are unique`() {
        val identifiers = contextRules.map { it.id }

        assertEquals(identifiers.distinct(), identifiers)
    }
}
