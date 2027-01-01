import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// A pure Kotlin/JVM module: no Android plugin, no Android dependency.

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("com.android.lint")
    id("unitcast.module-graph")
    id("unitcast.quality")
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
        freeCompilerArgs.addAll("-Xjdk-release=17", "-Xstrict-equality-for-structural-classes")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

dependencies {
    testImplementation(platform(library("junit-bom")))
    testImplementation(library("junit-jupiter"))
    testRuntimeOnly(library("junit-platform-launcher"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    printEvents()
}

lint {
    abortOnError = true
    warningsAsErrors = true
}
