plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.parser.core)
    implementation(projects.units)
}
