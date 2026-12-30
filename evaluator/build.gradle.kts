plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.parser.core)
    api(projects.units)
}
