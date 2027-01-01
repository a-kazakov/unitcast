plugins {
    id("unitcast.jvm.library")
}

// Tests only. The policy of the parser modules forbids them real units, and that of the language pack the rules.
dependencies {
    testImplementation(projects.converter)
    testImplementation(projects.engine)
    testImplementation(projects.evaluator)
    testImplementation(projects.language)
    testImplementation(projects.parser.core)
    testImplementation(projects.parser.rules)
    testImplementation(projects.rates)
    testImplementation(projects.units)
}

sourceSets.test {
    resources.srcDir(rootProject.file("core/data/corpus"))
}
