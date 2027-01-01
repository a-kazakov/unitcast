plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.parser.core)
    implementation(projects.units)
}

tasks.processResources {
    from(rootProject.file("core/data/language")) {
        into("net/akazakov/unitcast/language")
    }
}

sourceSets.test {
    resources.srcDir(rootProject.file("core/data/test"))
}
