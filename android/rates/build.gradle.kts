plugins {
    id("unitcast.jvm.library")
}

dependencies {
    implementation(projects.bindings)
    testRuntimeOnly(libs.jna)
}

tasks.test {
    dependsOn(":bindings:hostLibrary")
    systemProperty("jna.library.path", rootProject.file("../core/target/debug").absolutePath)
}
