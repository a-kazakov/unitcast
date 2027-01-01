plugins {
    id("unitcast.jvm.library")
}

// The declared dependencies of every module of the build, exported by `unitcast.module-graph`.
val moduleGraph = configurations.dependencyScope("moduleGraph")
val moduleGraphFiles =
    configurations.resolvable("moduleGraphFiles") {
        extendsFrom(moduleGraph.get())
        isTransitive = false
        attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(MODULE_GRAPH_USAGE)) }
    }

dependencies {
    val modules = rootProject.subprojects.filter { it != project && it.buildFile.exists() }
    modules.forEach { moduleGraph(project(it.path)) }
}

tasks.test {
    val graph: FileCollection = moduleGraphFiles.get()
    inputs.files(graph).withPropertyName("moduleGraph").withPathSensitivity(PathSensitivity.NAME_ONLY)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider { listOf("-Dunitcast.moduleGraph=${graph.asPath}") },
    )
}
