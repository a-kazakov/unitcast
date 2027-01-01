plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.parser.core)
}

tasks.processResources {
    from(rootProject.file("core/data/units")) {
        into("net/akazakov/unitcast/units")
    }
}
