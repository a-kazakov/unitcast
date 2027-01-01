package net.akazakov.unitcast.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModuleGraphTest {
    /** A graph that uses every allowed edge; each violation test below breaks it in one place. */
    private val graph =
        modulePolicies.map { (module, policy) ->
            ModuleDependencies(module, policy.projects, setOf(KOTLIN_STDLIB))
        }

    @Test
    fun `the build respects the module boundaries`() {
        val build = readModuleGraph(System.getProperty("unitcast.moduleGraph"))

        assertEquals(emptyList<String>(), moduleGraphViolations(build))
    }

    @Test
    fun `every allowed edge is valid`() {
        assertEquals(emptyList<String>(), moduleGraphViolations(graph))
    }

    @Test
    fun `violation - the parser core depends on the rules`() {
        assertEquals(
            listOf(":parser:core must not depend on :parser:rules"),
            moduleGraphViolations(graph.withProject(":parser:core", ":parser:rules")),
        )
    }

    @Test
    fun `violation - a parser module depends on the unit data`() {
        assertEquals(
            listOf(":parser:rules must not depend on :units"),
            moduleGraphViolations(graph.withProject(":parser:rules", ":units")),
        )
    }

    @Test
    fun `violation - parser tests depend on the unit data`() {
        val changed = graph.map { if (it.module == ":parser:rules") it.copy(testProjects = setOf(":units")) else it }

        assertEquals(
            listOf("Tests of :parser:rules must not depend on :units"),
            moduleGraphViolations(changed),
        )
    }

    @Test
    fun `violation - a parser module depends on Android`() {
        val changed =
            graph.map {
                if (it.module == ":parser:core") it.copy(externals = it.externals + "androidx.core:core") else it
            }

        assertEquals(
            listOf(":parser:core must not depend on androidx.core:core"),
            moduleGraphViolations(changed),
        )
    }

    @Test
    fun `violation - a module without a policy`() {
        assertEquals(
            listOf(":new has no entry in modulePolicies"),
            moduleGraphViolations(graph + ModuleDependencies(":new", emptySet(), emptySet())),
        )
    }

    private fun List<ModuleDependencies>.withProject(module: String, dependency: String): List<ModuleDependencies> =
        map { if (it.module == module) it.copy(projects = it.projects + dependency) else it }
}
