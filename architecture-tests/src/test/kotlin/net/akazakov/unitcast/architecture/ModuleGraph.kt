package net.akazakov.unitcast.architecture

import java.io.File

/** Dependencies one Gradle module declares. */
internal data class ModuleDependencies(
    val module: String,
    val projects: Set<String>,
    val externals: Set<String>,
    /** Projects that only the tests of the module use. */
    val testProjects: Set<String> = emptySet(),
)

/** What a module may depend on. Everything that is not listed is a violation. */
internal data class ModulePolicy(
    /** Holds for production code and for tests. */
    val projects: Set<String> = emptySet(),
    /** `null` means that any external library is allowed. */
    val externals: Set<String>? = setOf(KOTLIN_STDLIB),
)

internal const val KOTLIN_STDLIB = "org.jetbrains.kotlin:kotlin-stdlib"

/**
 * The module boundaries. Adding a module or an edge means
 * editing this table, which makes the change visible.
 */
internal val modulePolicies: Map<String, ModulePolicy> =
    mapOf(
        ":parser:core" to ModulePolicy(),
        ":parser:rules" to ModulePolicy(projects = setOf(":parser:core")),
        // Tests only: the check of real queries needs everything but the interface.
        ":corpus" to
            ModulePolicy(
                projects =
                setOf(
                    ":converter",
                    ":engine",
                    ":evaluator",
                    ":language:english",
                    ":parser:core",
                    ":parser:rules",
                    ":rates",
                    ":units",
                ),
            ),
        ":units" to ModulePolicy(projects = setOf(":parser:core")),
        ":language:english" to ModulePolicy(projects = setOf(":parser:core", ":units")),
        ":evaluator" to ModulePolicy(projects = setOf(":parser:core", ":units")),
        ":converter" to ModulePolicy(projects = setOf(":evaluator", ":parser:core", ":units")),
        ":rates" to ModulePolicy(projects = setOf(":units"), externals = null),
        // Wires the calculation together, so that the app, the command line and the corpus run the same code.
        ":engine" to
            ModulePolicy(
                projects =
                setOf(
                    ":converter",
                    ":evaluator",
                    ":language:english",
                    ":parser:core",
                    ":parser:rules",
                    ":units",
                ),
            ),
        // A tool for developers. The app does not depend on it.
        ":cli" to
            ModulePolicy(projects = setOf(":engine", ":language:english", ":parser:core", ":rates", ":units")),
        ":app" to
            ModulePolicy(
                projects =
                setOf(
                    ":converter",
                    ":engine",
                    ":evaluator",
                    ":language:english",
                    ":parser:core",
                    ":parser:rules",
                    ":rates",
                    ":units",
                ),
                externals = null,
            ),
    )

/** Returns one message for each broken boundary; an empty list means that the graph is valid. */
internal fun moduleGraphViolations(
    graph: List<ModuleDependencies>,
    policies: Map<String, ModulePolicy> = modulePolicies,
): List<String> {
    val modules = graph.map { it.module }.toSet()
    val unknown = (modules - policies.keys).map { "$it has no entry in modulePolicies" }
    val missing = (policies.keys - modules).map { "$it is in modulePolicies but not in the build" }
    val edges =
        graph.flatMap { module ->
            val policy = policies[module.module] ?: return@flatMap emptyList()
            val projects = module.projects - policy.projects
            val externals = policy.externals?.let { module.externals - it }.orEmpty()
            (projects + externals).map { "${module.module} must not depend on $it" } +
                (module.testProjects - policy.projects).map { "Tests of ${module.module} must not depend on $it" }
        }
    return unknown + missing + edges
}

/** Reads the files written by the `exportModuleGraph` tasks. */
internal fun readModuleGraph(path: String): List<ModuleDependencies> = path.split(File.pathSeparator).map { file ->
    val lines = File(file).readLines()
    val dependencies = lines.drop(1).map { it.substringBefore(' ') to it.substringAfter(' ') }
    ModuleDependencies(
        module = lines.first(),
        projects = dependencies.filter { it.first == "project" }.map { it.second }.toSet(),
        externals = dependencies.filter { it.first == "external" }.map { it.second }.toSet(),
        testProjects = dependencies.filter { it.first == "test-project" }.map { it.second }.toSet(),
    )
}
