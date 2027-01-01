package net.akazakov.unitcast.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal const val ROOT_PACKAGE = "net.akazakov.unitcast"
private const val CORE = "$ROOT_PACKAGE.parser.core"
private const val RULES = "$ROOT_PACKAGE.parser.rules"

/** The production classes of every module but `:app`. */
internal val productionClasses: JavaClasses by lazy {
    ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages(ROOT_PACKAGE)
}

/** Every rule runs twice: on the production classes, and on `fixture` classes that break it on purpose. */
class ClassRulesTest {
    private val production: JavaClasses = productionClasses
    private val fixture: JavaClasses = ClassFileImporter().importPackages("fixture")

    @Test
    fun `production classes of both parser modules are really imported`() {
        assertTrue(production.any { it.packageName.startsWith(CORE) })
        assertTrue(production.any { it.packageName.startsWith(RULES) })
    }

    @Test
    fun `the core does not know the rules`() {
        coreIgnoresRules(CORE, RULES).assertPasses(production)
        coreIgnoresRules("fixture.core", "fixture.rules").assertFails(fixture)
    }

    @Test
    fun `rules do not know each other or their registry`() {
        rulesAreIsolated(RULES).forEach { it.assertPasses(production) }
        rulesAreIsolated("fixture.rules").forEach { it.assertFails(fixture) }
    }

    @Test
    fun `the parser does not know Android or the unit data`() {
        parserIgnoresPlatformAndUnits(listOf(CORE, RULES), "$ROOT_PACKAGE.units").assertPasses(production)
        parserIgnoresPlatformAndUnits(listOf("fixture.core"), "fixture.units").assertFails(fixture)
    }

    @Test
    fun `the parser is deterministic`() {
        parserIsDeterministic(listOf(CORE, RULES)).forEach { it.assertPasses(production) }
        parserIsDeterministic(listOf("fixture.core")).forEach { it.assertFails(fixture) }
    }

    private fun ArchRule.assertPasses(classes: JavaClasses) {
        assertDoesNotThrow { check(classes) }
    }

    private fun ArchRule.assertFails(classes: JavaClasses) {
        assertThrows(AssertionError::class.java, { check(classes) }, description)
    }
}
