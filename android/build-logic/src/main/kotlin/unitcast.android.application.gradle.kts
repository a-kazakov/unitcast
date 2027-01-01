import com.android.build.api.dsl.ApplicationExtension

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
    id("unitcast.module-graph")
    id("unitcast.quality")
}

extensions.configure<ApplicationExtension> {
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }
    defaultConfig {
        minSdk = 26
        targetSdk = 37
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // Version bumps come from Dependabot; a new release must not turn an unrelated build red.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // The Rust tests run at the same time.
            all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4) }
        }
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

roborazzi {
    // Reference images are committed; `recordRoborazziDebug` rewrites them, `verifyRoborazziDebug` compares.
    outputDir = layout.projectDirectory.dir("src/test/screenshots")
}
