plugins {
    id("unitcast.jvm.library")
    application
}

application {
    mainClass = "net.akazakov.unitcast.cli.MainKt"
}

dependencies {
    implementation(projects.engine)
    implementation(projects.language.english)
    implementation(projects.parser.core)
    implementation(projects.rates)
    implementation(projects.units)
}
