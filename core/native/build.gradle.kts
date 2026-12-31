import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.library)
}

val stub = providers.gradleProperty("USE_STUB_NATIVE").map { it.toBoolean() }.getOrElse(false)
val cache: Directory = rootProject.layout.projectDirectory.dir(".native-cache")

// Building llama.cpp takes minutes per processor type, so x86_64 (emulators) is only built when a task needs it.
val requested = gradle.startParameter.taskNames
val phoneOnly = requested.isNotEmpty() && requested.all { "Arm64" in it }
val abis = if (phoneOnly) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64")

/** Downloads the two native libraries once, at fixed versions, and refuses anything that does not match its hash. */
abstract class FetchNativeDeps : DefaultTask() {
    @get:Input abstract val llamaCommit: Property<String>
    @get:Input abstract val sherpaWheels: MapProperty<String, String>
    @get:OutputDirectory abstract val llamaDir: DirectoryProperty
    @get:OutputDirectory abstract val sherpaDir: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun fetch() {
        fetchLlama()
        sherpaWheels.get().forEach { (abi, source) -> fetchSherpa(abi, source.substringBefore('#'), source.substringAfter('#')) }
    }

    /** Git checks the content itself: a commit id is a hash of all files. */
    private fun fetchLlama() {
        val dir = llamaDir.get().asFile
        val marker = dir.resolve(".git/fetched")
        if (marker.exists() && marker.readText() == llamaCommit.get()) return
        dir.deleteRecursively()
        dir.mkdirs()
        fun git(vararg arguments: String) = exec.exec { commandLine(listOf("git", "-C", dir.path) + arguments) }
        git("init", "--quiet")
        git("fetch", "--quiet", "--depth", "1", "https://github.com/ggml-org/llama.cpp", llamaCommit.get())
        git("-c", "advice.detachedHead=false", "checkout", "--quiet", "FETCH_HEAD")
        marker.writeText(llamaCommit.get())
    }

    private fun fetchSherpa(abi: String, url: String, sha256: String) {
        val root = sherpaDir.get().asFile
        val libs = root.resolve("jniLibs/$abi")
        val marker = root.resolve("$abi.sha256")
        if (marker.exists() && marker.readText() == sha256) return
        val wheel = temporaryDir.resolve("$abi.whl")
        logger.lifecycle("Downloading sherpa-onnx for $abi")
        URI(url).toURL().openStream().use { input -> wheel.outputStream().use { input.copyTo(it) } }
        val actual = MessageDigest.getInstance("SHA-256").digest(wheel.readBytes()).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "$url has SHA-256 $actual, expected $sha256" }
        libs.deleteRecursively()
        libs.mkdirs()
        ZipFile(wheel).use { zip ->
            for (entry in zip.entries()) {
                val target = when {
                    entry.name == "sherpa_onnx/include/sherpa-onnx/c-api/c-api.h" -> root.resolve("include/sherpa-onnx/c-api/c-api.h")
                    entry.name.startsWith("sherpa_onnx/lib/") && entry.name.substringAfterLast('/') in LIBRARIES -> libs.resolve(entry.name.substringAfterLast('/'))
                    else -> continue
                }
                target.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        check(libs.list()!!.toSet() == LIBRARIES) { "the sherpa-onnx package for $abi is not complete" }
        wheel.delete()
        marker.writeText(sha256)
    }

    private companion object {
        val LIBRARIES = setOf("libsherpa-onnx-c-api.so", "libonnxruntime.so")
    }
}

val fetchNativeDeps = tasks.register<FetchNativeDeps>("fetchNativeDeps") {
    description = "Downloads the pinned llama.cpp and sherpa-onnx."
    group = "build setup"
    llamaCommit = "f5e6915c28f10330885fcb9243a93ae98d3115ab"
    // 1.13.8 is the last version that has espeak-ng inside, which the Indonesian and British voices need to read text.
    sherpaWheels = mapOf(
        "arm64-v8a" to "https://files.pythonhosted.org/packages/81/bd/20952589f89451094a48935a8098dbf36eb252335f7023662c9bd2123c1c/sherpa_onnx_core-1.13.8-py3-none-android_24_arm64_v8a.whl#6bbde45a9f2efcc8647429cbb8e06718bfd4c2a55f831eb5482ffb5ab227af07",
        "x86_64" to "https://files.pythonhosted.org/packages/be/56/85f4f0830a34e44ff09490db07fddc971dad718b0379ac493f4e615e5ee1/sherpa_onnx_core-1.13.8-py3-none-android_24_x86_64.whl#8ac9a05109105cd263ca16f09ffc7ec077979c95ddf185ff3d62b83dd929ce29",
    ).filterKeys { it in abis }
    llamaDir = cache.dir("llama.cpp")
    sherpaDir = cache.dir("sherpa-onnx")
}

android {
    namespace = "com.assessforge.proedge.core.nativeai"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    ndkVersion = libs.versions.ndk.get()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        ndk { abiFilters += abis }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DASSESSFORGE_STUB_NATIVE=${if (stub) "ON" else "OFF"}",
                    "-DASSESSFORGE_LLAMA_DIR=${cache.dir("llama.cpp").asFile.invariantSeparatorsPath}",
                    "-DASSESSFORGE_SHERPA_DIR=${cache.dir("sherpa-onnx").asFile.invariantSeparatorsPath}",
                )
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }
    if (!stub) sourceSets["main"].jniLibs.directories.add(cache.dir("sherpa-onnx/jniLibs").asFile.path)
    // CMake may bring the linked sherpa-onnx library as well. Both copies are the same file.
    packaging { jniLibs.pickFirsts += "**/libsherpa-onnx-c-api.so" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The C++ code is the same in debug and release. Building it once saves half the time.
androidComponents { beforeVariants(selector().withBuildType("debug")) { it.enable = false } }

if (!stub) {
    tasks.matching { it.name == "preBuild" || it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
        .configureEach { dependsOn(fetchNativeDeps) }
}
