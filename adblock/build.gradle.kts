import java.net.URI
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.arvqa.novelreader.adblock"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/** Builds the adblock-rust JNI library for the app's ABIs. Needs cargo, cargo-ndk and the Android NDK. */
abstract class CargoNdkBuild @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:Internal
    abstract val cargoTargetDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun build() {
        exec.exec {
            workingDir = crateDir.get().asFile
            environment("CARGO_TARGET_DIR", cargoTargetDir.get().asFile.path)
            commandLine(
                "cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64", "--platform", "29",
                "-o", outputDir.get().asFile.path, "build", "--release", "--locked",
            )
        }
    }
}

/** Downloads the filter lists that are bundled as assets under filterlists/. */
abstract class DownloadFilterLists : DefaultTask() {
    @get:Input
    abstract val urls: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val dir = outputDir.get().dir("filterlists").asFile.apply { mkdirs() }
        urls.get().forEach { (name, url) -> dir.resolve(name).writeBytes(URI(url).toURL().readBytes()) }
    }
}

val cargoNdkBuild = tasks.register<CargoNdkBuild>("cargoNdkBuild") {
    crateDir = layout.projectDirectory.dir("rust")
    sources.from("rust/src", "rust/Cargo.toml", "rust/Cargo.lock")
    cargoTargetDir = layout.buildDirectory.dir("cargo")
    outputDir = layout.buildDirectory.dir("generated/jniLibs")
}

val downloadFilterLists = tasks.register<DownloadFilterLists>("downloadFilterLists") {
    urls = mapOf(
        "easylist.txt" to "https://easylist.to/easylist/easylist.txt",
        "easyprivacy.txt" to "https://easylist.to/easylist/easyprivacy.txt",
    )
    outputDir = layout.buildDirectory.dir("generated/filterlists")
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoNdkBuild, CargoNdkBuild::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(downloadFilterLists, DownloadFilterLists::outputDir)
    }
}
