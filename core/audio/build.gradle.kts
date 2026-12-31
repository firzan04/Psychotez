plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.assessforge.proedge.core.audio"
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
    api(project(":core:database"))
    implementation(project(":core:assets"))
    implementation(project(":core:native"))
    implementation(libs.androidx.core)
    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
