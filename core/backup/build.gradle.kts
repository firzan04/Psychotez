// The backup file: everything the user did, as text in one zip file, and the way back.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.assessforge.proedge.core.backup"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    buildTypes { debug { matchingFallbacks += "release" } } // :core:native has no debug variant
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:engine"))
    implementation(project(":core:importer"))
    implementation(project(":core:assets"))
    implementation(project(":core:media"))
    implementation(project(":core:ai"))
    implementation(project(":core:ui"))
    implementation(libs.androidx.core)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
