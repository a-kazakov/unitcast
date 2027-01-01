import org.gradle.api.artifacts.ProjectDependency

// Publishes the declared dependencies of this module, so that :architecture-tests can check the real
// module graph instead of parsing build files. Of the test dependencies only the projects matter:
// tests may use any library, but not a module that the production code must not know.

val exportModuleGraph =
    tasks.register<ExportModuleGraph>("exportModuleGraph") {
        module = project.path
        dependencies =
            provider {
                val declared = configurations.filter { it.isCanBeDeclared }
                val production =
                    declared
                        .filter { isProductionBucket(it.name) }
                        .flatMap { it.dependencies }
                        .map { if (it is ProjectDependency) "project ${it.path}" else "external ${it.group}:${it.name}" }
                val test =
                    declared
                        .filter { isTestBucket(it.name) }
                        .flatMap { it.dependencies }
                        .filterIsInstance<ProjectDependency>()
                        .filter { it.path != project.path }
                        .map { "test-project ${it.path}" }
                (production + test).distinct().sorted()
            }
        output = layout.buildDirectory.file("module-graph/${project.path.trim(':').replace(':', '-')}.txt")
    }

configurations.consumable("moduleGraphElements") {
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(MODULE_GRAPH_USAGE)) }
    outgoing.artifact(exportModuleGraph)
}
