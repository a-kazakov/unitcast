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
    // Every module but the Android one, so that the classes of a new module are checked without a change here.
    modules.filter { it.path != ":app" }.forEach { testImplementation(project(it.path)) }
    testImplementation(libs.archunit)
}

tasks.test {
    val graph: FileCollection = moduleGraphFiles.get()
    val rootDirectory = rootProject.layout.projectDirectory
    val sources =
        files(
            rootDirectory.dir("parser").asFileTree.matching { include("*/src/**") },
            rootDirectory.dir("units").asFileTree.matching { include("src/main/**") },
            rootDirectory.dir("language").asFileTree.matching { include("*/src/main/**") },
        )
    inputs.files(graph).withPropertyName("moduleGraph").withPathSensitivity(PathSensitivity.NAME_ONLY)
    inputs.files(sources).withPropertyName("sources").withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dunitcast.moduleGraph=${graph.asPath}",
                "-Dunitcast.rootDirectory=${rootDirectory.asFile}",
            )
        },
    )
}
