import java.util.Properties

plugins {
    id("unitcast.android.application")
}

val versionFile = rootProject.layout.projectDirectory.file("version.properties")
val releaseVersion =
    Properties().apply {
        load(providers.fileContents(versionFile).asText.get().reader())
    }

val signingKeystore: Provider<String> = providers.environmentVariable("SIGNING_KEYSTORE_FILE")
val signingPassword: Provider<String> = providers.environmentVariable("SIGNING_KEYSTORE_PASSWORD")

val ndkRevision = "29.0.14206865"
val sdk = androidComponents.sdkComponents.sdkDirectory
val core = rootProject.layout.projectDirectory.dir("../core")

// A pull request only needs the ABI of its emulator: `-Pabis=x86_64`. A release has all of them.
val abis =
    providers.gradleProperty("abis").orElse("arm64-v8a,armeabi-v7a,x86_64,x86").get().split(",")

// Only ci takes the profile `quick`, and never for a release.
val libraryProfile = providers.gradleProperty("libraryProfile").orElse("release").get()
val nativeLibraries =
    tasks.register<Exec>("nativeLibraries") {
        val script = rootProject.layout.projectDirectory.file("tools/native-libraries.sh")
        val output = layout.buildDirectory.dir("generated/core/jniLibs")
        inputs.file(script)
        inputs.property("ndk", ndkRevision)
        inputs.property("abis", abis)
        inputs.property("profile", libraryProfile)
        inputs.files(core.asFileTree.matching { exclude("target/**", "**/tests/**") })
        outputs.dir(output)
        commandLine(script.asFile, output.get().asFile, sdk.get().dir("ndk/$ndkRevision").asFile)
        args(libraryProfile)
        args(abis)
    }

abstract class VariantLibraries : Sync() {
    @get:OutputDirectory
    abstract val libraries: DirectoryProperty
}

androidComponents.onVariants { variant ->
    val packageLibraries =
        tasks.register<VariantLibraries>("package${variant.name.replaceFirstChar { it.uppercase() }}Core") {
            from(nativeLibraries)
            into(libraries)
        }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(packageLibraries, VariantLibraries::libraries)
}

android {
    ndkVersion = ndkRevision
    namespace = "net.akazakov.unitcast"

    defaultConfig {
        applicationId = "net.akazakov.unitcast"
        // Its application has a model that the tests control.
        testInstrumentationRunner = "net.akazakov.unitcast.ModelRunner"
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        ndk.abiFilters.retainAll(abis.toSet())
        versionName = releaseVersion.getProperty("versionName")
        versionCode = releaseVersion.getProperty("versionCode").toInt()
    }

    signingConfigs {
        // Only the release workflow provides the key; without it `assembleRelease` stays unsigned.
        if (signingKeystore.isPresent) {
            create("release") {
                storeFile = file(signingKeystore.get())
                storeType = "PKCS12"
                storePassword = signingPassword.get()
                keyAlias = "unitcast"
                keyPassword = signingPassword.get()
            }
        }
    }

    // Compress the text-heavy native libraries in the universal download.
    packaging.jniLibs.useLegacyPackaging = true

    bundle {
        // The examples and interface can use different languages.
        language { enableSplit = false }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            proguardFiles("proguard-rules.pro")
            optimization {
                enable = true
            }
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

dependencies {
    implementation(projects.bindings)
    implementation(projects.rates)
    implementation(libs.jna) { artifact { type = "aar" } }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mlkit.genai.prompt)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.junit4)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.junit4)
    testImplementation(libs.gson)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

tasks.withType<Test>().configureEach {
    val languages = core.dir("data/language")
    inputs.files(languages.file("languages.txt"), languages.file("world-places.txt"))
    systemProperty("unitcast.languages", languages.asFile.absolutePath)
}
