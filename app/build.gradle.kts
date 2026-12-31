plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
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
        versionName = "0.1.0"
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
            isMinifyEnabled = true
            isShrinkResources = true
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
    lint {
        checkDependencies = true // one report for all modules
        textReport = true
        checkReleaseBuilds = false // lint is a step of its own in CI
    }
}

dependencies {
    implementation(project(":core:native"))
    implementation(project(":core:database"))
    implementation(project(":core:assets"))
    implementation(project(":core:audio"))

    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.hilt.viewmodel.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.okhttp.mockwebserver)
}
