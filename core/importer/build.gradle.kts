plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The task itself and not its path as text: Gradle 9.9 stops for ever when it has to look up a path while it builds.
evaluationDependsOn(":core:native")
val fetchNativeDeps = project(":core:native").tasks.named("fetchNativeDeps")

/** :core:native downloads it together with the other libraries. */
val tesseract: Directory = rootProject.layout.projectDirectory.dir(".native-cache/tesseract")

android {
    namespace = "com.assessforge.proedge.core.importer"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    sourceSets["main"].jniLibs.directories.add(tesseract.dir("jniLibs").asFile.path)
    sourceSets["main"].assets.directories.add(tesseract.dir("assets").asFile.path)
    buildTypes { debug { matchingFallbacks += "release" } } // :core:native has no debug variant
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:rules"))
    implementation(project(":core:native"))
    api(project(":core:database"))
    api(project(":core:ui"))
    implementation(files(tesseract.file("tesseract.jar")).builtBy(fetchNativeDeps))
    implementation(libs.androidx.core)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(fetchNativeDeps) }
