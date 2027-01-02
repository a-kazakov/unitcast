import com.android.build.api.dsl.LibraryExtension

// Tests that run on a device in a process of their own. They know nothing of the app but its package.

plugins {
    id("com.android.library")
    id("unitcast.module-graph")
    id("unitcast.quality")
}

extensions.configure<LibraryExtension> {
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
    testOptions.targetSdk = 37
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}
