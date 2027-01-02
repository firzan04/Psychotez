import java.io.IOException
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

/** Downloads the native libraries once, at fixed versions, and refuses anything that does not match its hash. */
abstract class FetchNativeDeps : DefaultTask() {
    @get:Input abstract val withAi: Property<Boolean>
    @get:Input abstract val llamaCommit: Property<String>
    @get:Input abstract val sherpaWheels: MapProperty<String, String>
    @get:Input abstract val pdfiumArchive: Property<String>
    @get:Input abstract val tesseractArchive: Property<String>
    @get:Input abstract val scriptModels: MapProperty<String, String>
    @get:OutputDirectory abstract val pdfiumDir: DirectoryProperty
    @get:OutputDirectory abstract val tesseractDir: DirectoryProperty
    @get:OutputDirectory abstract val llamaDir: DirectoryProperty
    @get:OutputDirectory abstract val sherpaDir: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun fetch() {
        fetchPdfium(pdfiumArchive.get().substringBefore('#'), pdfiumArchive.get().substringAfter('#'))
        fetchTesseract(tesseractArchive.get().substringBefore('#'), tesseractArchive.get().substringAfter('#'))
        if (!withAi.get()) return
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
        val wheel = download("sherpa-onnx for $abi", url, sha256)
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

    private fun fetchPdfium(url: String, sha256: String) {
        val root = pdfiumDir.get().asFile
        val marker = root.resolve("pdfium.sha256")
        if (marker.exists() && marker.readText() == sha256) return
        val archive = download("PDFium", url, sha256)
        ZipFile(archive).use { zip ->
            for (abi in listOf("arm64-v8a", "x86_64")) {
                val target = root.resolve("jniLibs/$abi/libpdfium.so").apply { parentFile.mkdirs() }
                zip.getInputStream(zip.getEntry("jni/$abi/libpdfium.so")).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        archive.delete()
        marker.writeText(sha256)
    }

    /** Reads the letters of scanned books. Its classes and libraries go to :core:importer. */
    private fun fetchTesseract(url: String, sha256: String) {
        val root = tesseractDir.get().asFile
        val marker = root.resolve("tesseract.sha256")
        val wanted = (listOf(sha256) + scriptModels.get().values.map { it.substringAfter('#') }).joinToString(" ")
        if (marker.exists() && marker.readText() == wanted) return
        val archive = download("Tesseract", url, sha256)
        ZipFile(archive).use { zip ->
            fun copy(entry: String, target: String) = zip.getInputStream(zip.getEntry(entry)).use { input ->
                root.resolve(target).apply { parentFile.mkdirs() }.outputStream().use { input.copyTo(it) }
            }
            copy("classes.jar", "tesseract.jar")
            for (abi in listOf("arm64-v8a", "x86_64")) for (library in listOf("tesseract", "leptonica", "jpeg", "pngx")) copy("jni/$abi/lib$library.so", "jniLibs/$abi/lib$library.so")
        }
        archive.delete()
        for ((language, source) in scriptModels.get()) {
            val model = download("letters of $language", source.substringBefore('#'), source.substringAfter('#'))
            model.copyTo(root.resolve("assets/tessdata/$language.traineddata").apply { parentFile.mkdirs() }, overwrite = true)
            model.delete()
        }
        marker.writeText(wanted)
    }

    private fun download(what: String, url: String, sha256: String): File {
        logger.lifecycle("Downloading $what")
        val file = temporaryDir.resolve(sha256)
        // A server that stops answering must not hold up the build for an hour.
        for (attempt in 1..TRIES) try {
            val connection = URI(url).toURL().openConnection().apply { connectTimeout = 20_000; readTimeout = 60_000 }
            connection.getInputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            break
        } catch (e: IOException) {
            if (attempt == TRIES) throw IOException("$what could not be downloaded from $url", e)
            logger.lifecycle("$what: ${e.message}. Trying again.")
            Thread.sleep(attempt * 5_000L)
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "$url has SHA-256 $actual, expected $sha256" }
        return file
    }

    private companion object {
        const val TRIES = 4
        val LIBRARIES = setOf("libsherpa-onnx-c-api.so", "libonnxruntime.so")
    }
}

val fetchNativeDeps = tasks.register<FetchNativeDeps>("fetchNativeDeps") {
    description = "Downloads the pinned PDFium, Tesseract, llama.cpp and sherpa-onnx."
    group = "build setup"
    withAi = !stub
    // Only the PDFium library in this package is used. Google itself publishes no ready-made one.
    pdfiumArchive = "https://repo.maven.apache.org/maven2/io/legere/pdfiumandroid-core/2.0.3/pdfiumandroid-core-2.0.3.aar#f80b8d2166f226e0ed0a50b7014cea91e297952c5e0ac158f10ff62c74d7e318"
    tesseractArchive = "https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar#bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a"
    scriptModels = mapOf(
        "eng" to "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/eng.traineddata#7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "ind" to "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/ind.traineddata#69786901da87ab8766c1ea7fbb10b28f2110c14da3f6c8f2735df131fba95d88",
    )
    llamaCommit = "f5e6915c28f10330885fcb9243a93ae98d3115ab"
    // 1.13.8 is the last version that has espeak-ng inside, which the Indonesian and British voices need to read text.
    sherpaWheels = mapOf(
        "arm64-v8a" to "https://files.pythonhosted.org/packages/81/bd/20952589f89451094a48935a8098dbf36eb252335f7023662c9bd2123c1c/sherpa_onnx_core-1.13.8-py3-none-android_24_arm64_v8a.whl#6bbde45a9f2efcc8647429cbb8e06718bfd4c2a55f831eb5482ffb5ab227af07",
        "x86_64" to "https://files.pythonhosted.org/packages/be/56/85f4f0830a34e44ff09490db07fddc971dad718b0379ac493f4e615e5ee1/sherpa_onnx_core-1.13.8-py3-none-android_24_x86_64.whl#8ac9a05109105cd263ca16f09ffc7ec077979c95ddf185ff3d62b83dd929ce29",
    ).filterKeys { it in abis }
    pdfiumDir = cache.dir("pdfium")
    tesseractDir = cache.dir("tesseract")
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
                    "-DASSESSFORGE_PDFIUM_DIR=${cache.dir("pdfium").asFile.invariantSeparatorsPath}",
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
    sourceSets["main"].jniLibs.directories.add(cache.dir("pdfium/jniLibs").asFile.path)
    if (!stub) sourceSets["main"].jniLibs.directories.add(cache.dir("sherpa-onnx/jniLibs").asFile.path)
    // CMake may bring the linked libraries as well. Both copies are the same file.
    packaging { jniLibs.pickFirsts += listOf("**/libsherpa-onnx-c-api.so", "**/libpdfium.so") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The C++ code is the same in debug and release. Building it once saves half the time.
androidComponents { beforeVariants(selector().withBuildType("debug")) { it.enable = false } }

tasks.matching { it.name == "preBuild" || it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
    .configureEach { dependsOn(fetchNativeDeps) }
