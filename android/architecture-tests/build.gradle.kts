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
    val repository = rootDir.parentFile
    val graph: FileCollection = moduleGraphFiles.get()
    inputs.files(graph).withPropertyName("moduleGraph").withPathSensitivity(PathSensitivity.NAME_ONLY)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-Dunitcast.moduleGraph=${graph.asPath}", "-Dunitcast.repository=${repository.path}")
        },
    )

    // The source checks read the app, its texts in the store, the kinds of answers and the allowed differences.
    inputs
        .files(
            fileTree(repository.resolve("android/app/src/main")) {
                include("kotlin/**", "res/**/*.xml", "res/raw*/**")
            },
            fileTree(repository.resolve("android/fastlane/metadata")) { include("**/*.txt") },
            repository.resolve("core/bindings/src/output.rs"),
            repository.resolve("core/data/test/differences.txt"),
        ).withPropertyName("sources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
