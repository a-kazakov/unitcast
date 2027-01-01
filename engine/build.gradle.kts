plugins {
    id("unitcast.jvm.library")
}

dependencies {
    api(projects.evaluator)
    api(projects.parser.core)
    api(projects.units)
    implementation(projects.converter)
    implementation(projects.language)
    implementation(projects.parser.rules)
}

sourceSets.test {
    resources.srcDir(rootProject.file("core/data/test"))
}
