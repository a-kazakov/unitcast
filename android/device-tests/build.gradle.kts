plugins {
    id("unitcast.device.tests")
}

android {
    namespace = "net.akazakov.unitcast.device"
}

dependencies {
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit4)
}
