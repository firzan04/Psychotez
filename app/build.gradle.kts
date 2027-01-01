import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing comes from the environment only, in CI from GitHub Secrets. See signing/README.md.
fun secret(name: String): String? = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
val releaseKey = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD").map(::secret)
val hasReleaseKey = releaseKey.all { it != null }

// Android refuses an update with a lower number. The time of the last commit only grows, and it is the same in CI and
// on every computer. Without git (a downloaded ZIP of the source) the number is 1.
val minutesSince2026 = providers.exec {
    commandLine("git", "show", "-s", "--format=%ct", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { text -> text.trim().toLongOrNull()?.let { ((it - 1_767_225_600) / 60).toInt() } ?: 1 }

// The page "About" leads to exactly this source. Empty without git.
val commit = providers.exec { commandLine("git", "rev-parse", "HEAD"); isIgnoreExitValue = true }.standardOutput.asText.map { text -> text.trim().takeIf { it.matches(Regex("[0-9a-f]{40}")) }.orEmpty() }

// Gradle fetches the Android that Robolectric runs on, so that its cache and its mirrors also hold for this file.
val robolectricAndroid: Configuration by configurations.creating { isTransitive = false }
val robolectricOldest: Configuration by configurations.creating { isTransitive = false } // of its own, or only the newer one would win
val testAndroid = layout.buildDirectory.dir("robolectric")
val fetchTestAndroid = tasks.register<Sync>("fetchTestAndroid") {
    from(robolectricAndroid, robolectricOldest)
    into(testAndroid)
}

android {
    namespace = "com.assessforge.proedge"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "com.assessforge.proedge"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = minutesSince2026.get()
        versionName = "1.0.0"
        buildConfigField("String", "COMMIT", "\"${commit.get()}\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // The same public debug key on every computer, so that a new build installs over the old one.
        getByName("debug") { storeFile = rootProject.file("signing/debug.keystore") }
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseKey[0]!!)
                storePassword = releaseKey[1]
                keyAlias = releaseKey[2]
                keyPassword = releaseKey[3]
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            matchingFallbacks += "release" // :core:native has no debug variant
        }
        release {
            val keepNames = providers.gradleProperty("keepNames").isPresent // for scripts/record_profile.sh
            isMinifyEnabled = !keepNames
            isShrinkResources = !keepNames
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                // Clearly another app than the real one: anybody can sign with the debug key.
                signingConfig = signingConfigs.getByName("debug")
                applicationIdSuffix = ".debug"
                versionNameSuffix = "-debugkey"
            }
        }
    }

    flavorDimensions += "abi"
    productFlavors {
        create("arm64") {
            dimension = "abi"
            isDefault = true
            ndk { abiFilters += "arm64-v8a" }
        }
        create("universal") {
            dimension = "abi"
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        // llama.cpp looks for its processor-specific libraries as real files next to the app.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
    // Tests that run on a phone as well as on a computer.
    for (set in listOf("test", "androidTest")) sourceSets[set].kotlin.directories.add("src/sharedTest/kotlin")
    testOptions {
        // The screens also run on a computer, without an emulator.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            it.testLogging {
                exceptionFormat = TestExceptionFormat.FULL // on GitHub the log is all there is to read
                if (providers.environmentVariable("CI").isPresent) events(TestLogEvent.STARTED, TestLogEvent.FAILED) // and it names the test that stands still
            }
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.dependsOn(fetchTestAndroid)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", testAndroid.get().asFile.path)
            // Both only for RealLibraryTest, see there.
            it.inputs.property("library", providers.environmentVariable("PSYCHOTEZ_LIBRARY").orElse(""))
            providers.environmentVariable("PSYCHOTEZ_NATIVE").orNull?.let { path -> it.systemProperty("java.library.path", path) }
            it.systemProperty("screens.out", layout.buildDirectory.dir("screens").get().asFile.path)
        }
    }
    lint {
        checkDependencies = true // one report for all modules
        textReport = true
        error += listOf("MissingTranslation", "ExtraTranslation")
        checkReleaseBuilds = false // lint is a step of its own in CI
    }
}

dependencies {
    implementation(project(":core:native"))
    implementation(project(":core:database"))
    implementation(project(":core:assets"))
    implementation(project(":core:audio"))
    implementation(project(":core:importer"))
    implementation(project(":core:session"))
    implementation(project(":core:engine"))
    implementation(project(":core:backup"))
    implementation(project(":core:media"))
    implementation(project(":core:ui"))
    implementation(project(":core:ai"))
    implementation(project(":feature:library"))
    implementation(project(":feature:practice"))
    implementation(project(":feature:spatial"))
    implementation(project(":feature:games"))
    implementation(project(":feature:tapgrid"))
    implementation(project(":feature:etray"))
    implementation(project(":feature:today"))
    implementation(project(":feature:results"))
    implementation(project(":feature:personality"))
    implementation(project(":feature:interview"))
    implementation(project(":feature:code"))
    implementation(project(":feature:assistant"))
    implementation(project(":feature:widget"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.viewmodel.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    robolectricAndroid(libs.robolectric.android)
    robolectricOldest(libs.robolectric.oldest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.sqlite.bundled.jvm)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.glance.appwidget)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.okhttp.mockwebserver)
}
