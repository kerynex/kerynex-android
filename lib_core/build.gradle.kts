import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.ksp)
  alias(libs.plugins.hilt)
}

android {
  namespace = "io.github.kerynex.android.core"
  compileSdk = 37
  ndkVersion = "28.2.13676358"
  defaultConfig {
    minSdk = 26
    consumerProguardFiles("consumer-rules.pro")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
  implementation(project(":protocol"))
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)
  implementation(libs.core.ktx)
  implementation(libs.glide)
  implementation(libs.coroutines.android)
  implementation(libs.datastore.preferences)
  implementation(libs.work.runtime)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.messaging)
  // Pin the archives used transitively by WorkManager and DataStore for the release notice catalog.
  constraints {
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0")
  }

  testImplementation(libs.junit)
  testImplementation("org.json:json:20240303")
  testImplementation(libs.robolectric)
  androidTestImplementation(libs.junit)
  androidTestImplementation(libs.test.runner)
}

abstract class BuildRust @Inject constructor(
  private val runner: ExecOperations,
  private val files: FileSystemOperations
) : DefaultTask() {
  @get:Input abstract val debugAbi: Property<String>
  @get:Input abstract val release: Property<Boolean>
  @get:Input abstract val ndk: Property<String>
  @get:InputFile abstract val descriptor: RegularFileProperty
  @get:InputFiles abstract val sources: ConfigurableFileCollection
  @get:Internal abstract val directory: DirectoryProperty
  @get:Internal abstract val targetRoot: DirectoryProperty
  @get:OutputDirectory abstract val output: DirectoryProperty

  @TaskAction
  fun compileNative() {
    val targets = mapOf(
      "armeabi-v7a" to "armv7-linux-androideabi", "arm64-v8a" to "aarch64-linux-android",
      "x86" to "i686-linux-android", "x86_64" to "x86_64-linux-android"
    )
      .filterKeys { release.get() || debugAbi.get()
        .isEmpty() || it == debugAbi.get() }
    require(targets.isNotEmpty())
    val arguments = mutableListOf("ndk", "--platform", "26")
    targets.keys.forEach { arguments.addAll(listOf("-t", it)) }
    arguments.addAll(listOf("build", "--locked", "-p", "kerynex-android"))
    if (release.get()) {
      arguments.add("--release")
    }
    runner.exec {
      workingDir(directory.get().asFile)
      environment("ANDROID_NDK_HOME", ndk.get())
      environment("KERYNEX_DESCRIPTOR", descriptor.get().asFile.absolutePath)
      environment("CARGO_TARGET_DIR", targetRoot.get().asFile.absolutePath)
      executable("cargo")
      args(arguments)
    }
    val profile = if (release.get()) "release" else "debug"
    files.sync {
      into(output)
      targets.forEach { (abi, triple) ->
        val library = targetRoot.file("$triple/$profile/libkerynex.so")
          .get().asFile
        check(library.isFile) { "Missing $abi native library" }
        from(library) { into(abi) }
      }
    }
  }
}

val schema = rootProject.layout.projectDirectory.file("protocol/build/rust/kerynex.bin")
val debugArchitecture = providers.gradleProperty("kerynex.debugAbi")
  .orElse("")
androidComponents {
  val ndkPath = sdkComponents.ndkDirectory.map { it.asFile.absolutePath }
  onVariants { variant ->
    val optimized = "release" == variant.buildType
    val builder = tasks.register<BuildRust>("build${variant.name.replaceFirstChar { it.uppercase() }}Rust") {
      dependsOn(":protocol:rustDescriptor")
      descriptor.set(schema)
      directory.set(layout.projectDirectory)
      sources.from(fileTree("rust"), file("Cargo.toml"), file("Cargo.lock"))
      ndk.set(ndkPath)
      release.set(optimized)
      debugAbi.set(debugArchitecture)
      targetRoot.set(layout.buildDirectory.dir("cargo"))
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(builder, BuildRust::output)
  }
}

val hostLibrary = tasks.register<Exec>("buildHostRust") {
  dependsOn(":protocol:rustDescriptor")
  inputs.files(fileTree("rust"), file("Cargo.toml"), file("Cargo.lock"), schema)
  outputs.file(layout.projectDirectory.file("target/debug/${System.mapLibraryName("kerynex")}"))
  environment("KERYNEX_DESCRIPTOR", schema.asFile.absolutePath)
  commandLine("cargo", "build", "--locked", "--target-dir", layout.projectDirectory.dir("target").asFile.absolutePath, "-p", "kerynex-android")
}
tasks.withType<Test>()
  .configureEach {
    dependsOn(hostLibrary)
    systemProperty("java.library.path", layout.projectDirectory.dir("target/debug").asFile.absolutePath)
  }
