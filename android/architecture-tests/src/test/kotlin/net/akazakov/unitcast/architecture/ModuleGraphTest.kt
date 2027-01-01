package net.akazakov.unitcast.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModuleGraphTest {
    /** A graph that uses every allowed edge; each violation test below breaks it in one place. */
    private val graph =
        modulePolicies.map { (module, policy) ->
            ModuleDependencies(module, policy.projects, policy.externals ?: setOf(KOTLIN_STDLIB))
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
    fun `violation - the bindings depend on rates`() {
        assertEquals(
            listOf(":bindings must not depend on :rates"),
            moduleGraphViolations(graph.withProject(":bindings", ":rates")),
        )
    }

    @Test
    fun `violation - rates depend on the app`() {
        assertEquals(
            listOf(":rates must not depend on :app"),
            moduleGraphViolations(graph.withProject(":rates", ":app")),
        )
    }

    @Test
    fun `violation - tests of rates depend on the app`() {
        val changed = graph.map { if (it.module == ":rates") it.copy(testProjects = setOf(":app")) else it }

        assertEquals(
            listOf("Tests of :rates must not depend on :app"),
            moduleGraphViolations(changed),
        )
    }

    @Test
    fun `violation - the bindings depend on Android`() {
        val changed =
            graph.map {
                if (it.module == ":bindings") it.copy(externals = it.externals + "androidx.core:core") else it
            }

        assertEquals(
            listOf(":bindings must not depend on androidx.core:core"),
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

    @Test
    fun `violation - a module in the policy is missing from the build`() {
        assertEquals(
            listOf(":rates is in modulePolicies but not in the build"),
            moduleGraphViolations(graph.filterNot { it.module == ":rates" }),
        )
    }

    private fun List<ModuleDependencies>.withProject(module: String, dependency: String): List<ModuleDependencies> =
        map { if (it.module == module) it.copy(projects = it.projects + dependency) else it }
}
