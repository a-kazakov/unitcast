plugins {
    id("unitcast.jvm.library")
}

// Tests only. The policy of the parser modules forbids them real units, and that of the language pack the rules.
dependencies {
    testImplementation(projects.language.english)
    testImplementation(projects.parser.core)
    testImplementation(projects.parser.rules)
}
