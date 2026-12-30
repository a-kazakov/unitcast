package net.akazakov.unitcast.parser.rules

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ContextRulesTest {
    @Test
    fun `rule identifiers are unique`() {
        val identifiers = contextRules.map { it.id }

        assertEquals(identifiers.distinct(), identifiers)
    }

    @Test
    fun `every rule has a package of its own`() {
        val packages = contextRules.map { it.javaClass.packageName }

        assertEquals(packages.distinct(), packages)
    }
}
