import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension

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
            // Each fork takes the time and the memory of Robolectric again.
            all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4) }
        }
    }
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants(selector().withBuildType("release")) { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val check =
            tasks.register<CheckManifestClasses>("check${name}ManifestClasses") {
                apks = variant.artifacts.get(SingleArtifact.APK)
                manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
                report = layout.buildDirectory.file("reports/manifest-classes/${variant.name}.txt")
            }
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(check) }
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
