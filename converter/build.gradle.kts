plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.evaluator)
    api(projects.parser.core)
    api(projects.units)
}
