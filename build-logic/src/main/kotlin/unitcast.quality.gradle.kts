import dev.detekt.gradle.Detekt

// Static analysis (detekt), formatting (ktlint through detekt) and Compose rules in one task: `detekt`.

plugins {
    id("dev.detekt")
}

detekt {
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(rootProject.layout.projectDirectory.file("config/detekt/detekt.yml"))
    source.setFrom(
        layout.projectDirectory.dir("src"),
        layout.projectDirectory.file("build.gradle.kts"),
    )
}

dependencies {
    detektPlugins(library("detekt-rules-ktlint"))
    detektPlugins(library("compose-rules-detekt"))
}

tasks.withType<Detekt>().configureEach {
    exclude("**/resources/**", "**/build/**")
}
