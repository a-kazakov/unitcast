plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.evaluator)
    api(projects.units)
}
