plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.evaluator)
    api(projects.parser.core)
    api(projects.units)
    implementation(projects.converter)
    implementation(projects.language.english)
    implementation(projects.parser.rules)
}
