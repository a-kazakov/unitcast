plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.evaluator)
    api(projects.parser.core)
    api(projects.units)
}

tasks.processResources {
    from(rootProject.file("core/data/converter")) {
        into("net/akazakov/unitcast/converter")
    }
}
