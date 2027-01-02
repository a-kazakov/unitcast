plugins {
    id("org.jetbrains.kotlin.jvm")
    id("unitcast.module-graph")
    id("unitcast.quality")
}

kotlin {
    compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    sourceSets.main { kotlin.srcDir("generated") }
}

dependencies {
    compileOnly(libs.jna)
    testImplementation(libs.jna)
    testImplementation(libs.gson)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

val core = rootProject.layout.projectDirectory.dir("../core")
val hostLibrary =
    tasks.register<Exec>("hostLibrary") {
        workingDir(core)
        inputs.files(core.asFileTree.matching { exclude("target/**", "**/tests/**") })
        // The same features as in tools/generate-bindings.sh, or Cargo would compile everything twice.
        commandLine("cargo", "rustc", "--locked", "-p", "unitcast-bindings", "--features", "generator")
        args("--lib", "--crate-type", "cdylib")
    }

tasks.test {
    useJUnitPlatform()
    dependsOn(hostLibrary)
    val samples = rootProject.layout.projectDirectory.file("app/src/test/resources/answers.json")
    val update = providers.gradleProperty("updateSamples").orNull?.let { it.isEmpty() || it.toBoolean() } == true
    inputs.files(samples, samples.asFile.resolveSibling("symbols.json"))
    inputs.file(core.file("target/debug/${System.mapLibraryName("unitcast_bindings")}"))
    systemProperty("unitcast.samples", samples.asFile.absolutePath)
    systemProperty("unitcast.updateSamples", update)
    systemProperty("jna.library.path", core.dir("target/debug").asFile.absolutePath)
    inputs.file(core.file("data/corpus/rates-usd.json"))
    systemProperty("unitcast.rates", core.file("data/corpus/rates-usd.json").asFile.absolutePath)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}
