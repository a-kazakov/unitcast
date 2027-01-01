plugins {
    id("unitcast.jvm.library")
}

dependencies {
    implementation(projects.bindings)
    testRuntimeOnly(libs.jna)
}

tasks.test {
    dependsOn(":bindings:hostLibrary")
    val libraries = rootProject.file("../core/target/debug")
    inputs.file(libraries.resolve(System.mapLibraryName("unitcast_bindings")))
    systemProperty("jna.library.path", libraries.absolutePath)
}
