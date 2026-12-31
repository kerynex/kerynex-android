import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

val kerynexLocalProperties = Properties()
  .apply {
      rootProject.file("local.properties")
        .takeIf { it.isFile }
        ?.inputStream()
        ?.use { this.load(it) }
  }

fun kerynexProperty(gradleName: String, environmentName: String) =
    providers.gradleProperty(gradleName)
      .orElse(providers.environmentVariable(environmentName))
      .let { provider ->
          kerynexLocalProperties.getProperty(gradleName)
            ?.let(provider::orElse) ?: provider
      }

fun String.toBuildConfigString(): String =
    "\"" + replace("\\", "\\\\")
      .replace("\"", "\\\"") + "\""

val releaseStoreFile = kerynexProperty("kerynex.releaseStoreFile", "KERYNEX_RELEASE_STORE_FILE")
val releaseStorePassword = kerynexProperty("kerynex.releaseStorePassword", "KERYNEX_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = kerynexProperty("kerynex.releaseKeyAlias", "KERYNEX_RELEASE_KEY_ALIAS")
val releaseKeyPassword = kerynexProperty("kerynex.releaseKeyPassword", "KERYNEX_RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
)
  .all { it.isPresent && it.get()
    .isNotBlank() }

android {
    namespace = "io.github.kerynex.android"
    compileSdk = 37
    androidResources {
        noCompress += "pack"
    }

    defaultConfig {
        applicationId = "io.github.kerynex.android"
        minSdk = 26
        targetSdk = 36
        val releaseVersion = providers.environmentVariable("KERYNEX_RELEASE_VERSION")
          .orElse("0.1.0")
          .get()
        val parts = releaseVersion.split(".")
          .map { it.toInt() }
        require(parts.size == 3 && parts[0] in 0..2099 && parts.drop(1)
          .all { it in 0..999 }) {
            "Use a numeric release version with minor and patch below 1000"
        }
        val releaseCode = parts[0] * 1_000_000 + parts[1] * 1_000 + parts[2]
        require(releaseCode > 0)
        versionCode = releaseCode
        versionName = releaseVersion

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val defaultApiBaseUrl = kerynexProperty("kerynex.apiBaseUrl", "KERYNEX_API_BASE_URL")
          .orElse("https://kerynex.codectn.com")
          .get()
        val defaultWsUrl = kerynexProperty("kerynex.wsUrl", "KERYNEX_WS_URL")
          .orElse(defaultApiBaseUrl.trimEnd('/')
            .replaceFirst("http", "ws") + "/ws")
          .get()

        buildConfigField("String", "KERYNEX_API_BASE_URL", defaultApiBaseUrl.toBuildConfigString())
        buildConfigField("String", "KERYNEX_WS_URL", defaultWsUrl.toBuildConfigString())

        val firebaseResources = mapOf(
            "google_app_id" to kerynexProperty(
                "kerynex.firebaseApplicationId",
                "KERYNEX_FIREBASE_APPLICATION_ID"
            ),
            "google_api_key" to kerynexProperty("kerynex.firebaseApiKey", "KERYNEX_FIREBASE_API_KEY"),
            "gcm_defaultSenderId" to kerynexProperty(
                "kerynex.firebaseSenderId",
                "KERYNEX_FIREBASE_SENDER_ID"
            ),
            "project_id" to kerynexProperty("kerynex.firebaseProjectId", "KERYNEX_FIREBASE_PROJECT_ID")
        )
        val firebase = firebaseResources.mapValues { it.value.orNull.orEmpty().trim() }
        if (firebase.values.any { it.isNotEmpty() } ||
            providers.environmentVariable("KERYNEX_REQUIRE_FIREBASE").orNull == "true") {
            require(firebase.values.all { it.isNotBlank() }) {
                "Set all four Firebase Android client properties or leave them all unset"
            }
            val sender = firebase.getValue("gcm_defaultSenderId")
            require(sender.all { it in '0'..'9' } &&
                firebase.getValue("google_app_id").matches(Regex("1:$sender:android:[0-9a-f]+")) &&
                firebase.getValue("google_api_key").matches(Regex("AIza[0-9A-Za-z_-]{35}")) &&
                firebase.getValue("project_id").matches(Regex("[a-z][a-z0-9-]{4,28}[a-z0-9]"))) {
                "Check the Firebase Android app ID, sender ID, API key and project ID"
            }
            firebase.forEach { (name, value) -> resValue("string", name, value) }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        val targets = mapOf(
            "v7" to listOf("armeabi-v7a"), "v8" to listOf("arm64-v8a"),
            "intel" to listOf("x86"), "intel64" to listOf("x86_64"),
            "arm" to listOf("armeabi-v7a", "arm64-v8a"),
            "universal" to listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        )
        targets.forEach { (name, abis) ->
            create(name) {
                dimension = "distribution"
                ndk.abiFilters.addAll(abis)
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile.get())
                storePassword = releaseStorePassword.get()
                keyAlias = releaseKeyAlias.get()
                keyPassword = releaseKeyPassword.get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        resValues = true
    }

}

// Google runtime archives ship an index of UTF-8 byte ranges, sometimes with
// multiple names pointing to one text. Preserve distinct texts for the same name.
abstract class CollectNotices : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archives: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val materials: DirectoryProperty

    private fun digest(bytes: ByteArray) =
        HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256")
            .digest(bytes))

    @TaskAction
    fun collect() {
        val directory = output.dir("third-party")
          .get().asFile
        directory.deleteRecursively()
        check(directory.mkdirs())
        val sources = materials.get().asFile
        val catalog = mutableMapOf<String, Pair<String, String>>()
        sources.resolve("runtime.tsv")
          .forEachLine { row ->
              val fields = row.split('\t')
              require(fields.size == 4 && fields.last() in setOf("release", "debug"))
              val (name, policy, hash) = fields
              require(name.split(':').size == 3 && hash.matches(Regex("[a-f0-9]{64}")))
              check(catalog.put(hash, name to policy) == null) { "Duplicate archive for $name" }
          }
        val entries = sortedSetOf<String>()
        fun add(name: String, text: ByteArray) {
            require(name.isNotBlank() && name.none { it.isISOControl() } && text.isNotEmpty())
            text.decodeToString(throwOnInvalidSequence = true)
            val hash = digest(text)
            if (entries.add("$name\t$hash")) {
                val target = directory.resolve("$hash.txt")
                if (!target.exists()) target.writeBytes(text)
            }
        }
        val standalone = Regex("META-INF/(.*/)?(LICENSE|LICENCE|NOTICE|COPYING|COPYRIGHT)([._-].*)?", RegexOption.IGNORE_CASE)
        add("Material Symbols Rounded (Google)", sources.resolve("Apache-2.0.txt")
          .readBytes())
        add("Noto Emoji (Google)", sources.resolve("Apache-2.0.txt")
          .readBytes())
        add("Noto Emoji and emoji-data", sources.resolve("emoji.txt")
          .readBytes())
        val native = sources.resolve("native")
        native.resolve("index.tsv")
          .forEachLine { row ->
              val (label, hash) = row.split('\t')
              val bytes = native.resolve("$hash.txt")
                .readBytes()
              check(digest(bytes) == hash)
              add(label, bytes)
          }
        val packaged = sortedSetOf<String>()
        archives.forEach { file ->
            val hash = digest(file.readBytes())
            val (module, policy) = checkNotNull(catalog[hash]) {
                "Review ${file.name} ($hash) and update app/notices/runtime.tsv"
            }
            packaged.add(module)
            ZipFile(file)
              .use { zip ->
                  val notices = zip.entries()
                    .asSequence()
                    .filter { !it.isDirectory && standalone.matches(it.name) }
                    .toList()
                  for (entry in notices) add(module, zip.getInputStream(entry)
                    .use { it.readBytes() })
                  when (policy) {
                      "archive" -> check(notices.isNotEmpty()) { "Missing archive notices for $module" }
                      "apache" -> add(module, sources.resolve("Apache-2.0.txt")
                        .readBytes())
                      "glide" -> add(module, sources.resolve("glide.txt")
                        .readBytes())
                      "protobuf" -> add(module, sources.resolve("protobuf.txt")
                        .readBytes())
                      "android-sdk" -> add(module, "Android Software Development Kit License\nhttps://developer.android.com/studio/terms.html".encodeToByteArray())
                      "camera" -> {
                          check(notices.isNotEmpty())
                          val license = sources.resolve("libyuv.txt")
                            .readBytes()
                          add(module, license)
                          add("libyuv (CameraX)", license)
                      }
                      else -> error("Unknown notice source for $module")
                  }
                  val index = zip.getEntry("third_party_licenses.json")
                  val content = zip.getEntry("third_party_licenses.txt")
                  if (index == null && content == null) return@use
                  check(index != null && content != null) { "Incomplete notices in ${file.name}" }
                  val labels = zip.getInputStream(index)
                    .use { JsonSlurper()
                      .parse(it, "UTF-8") as Map<*, *> }
                  val bytes = zip.getInputStream(content)
                    .use { it.readBytes() }
                  check(labels.isEmpty() == bytes.isEmpty()) { "Unindexed notices in ${file.name}" }
                  for ((name, range) in labels) {
                      require(name is String && name.isNotBlank() && name.none { it.isISOControl() })
                      require(range is Map<*, *>)
                      val start = range["start"] as Int
                      val length = range["length"] as Int
                      require(start >= 0 && length > 0 && start <= bytes.size - length)
                      val text = bytes.copyOfRange(start, start + length)
                      add(name, text)
                  }
              }
        }
        directory.parentFile.resolve("runtime-modules.tsv")
          .writeText(packaged.joinToString("\n", postfix = "\n"))
        check(entries.isNotEmpty()) { "No runtime notices found" }
        directory.resolve("index.tsv")
          .writeText(entries.joinToString("\n", postfix = "\n"))
    }
}

androidComponents.beforeVariants { variant ->
    if (variant.buildType == "debug") {
        variant.enable = variant.productFlavors.single().second == "universal"
    }
}

androidComponents.onVariants { variant ->
    if ("debug" == variant.buildType) {
        providers.gradleProperty("kerynex.debugAbi").orNull
          ?.let { abi ->
              val supported = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
              require(abi in supported)
              variant.packaging.jniLibs.excludes.addAll(supported.filterNot { it == abi }
                .map { "**/$it/*.so" })
          }
    }
    val distribution = variant.productFlavors.single().second
    val suffix = mapOf("v7" to "armeabi-v7a", "v8" to "arm64-v8a", "intel" to "x86", "intel64" to "x86_64")
      .getOrDefault(distribution, distribution)
    variant.outputs.forEach { artifact ->
        artifact.outputFileName.set(artifact.versionName.map { version ->
            if (variant.buildType == "release") "Kerynex-$version-$suffix.apk" else "app-debug.apk"
        })
    }
    val dependencies = variant.runtimeConfiguration.incoming.artifactView {
        componentFilter { it is ModuleComponentIdentifier }
    }.files
    val task = tasks.register<CollectNotices>("collect${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
        archives.from(dependencies)
        materials.set(layout.projectDirectory.dir("notices"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(task, CollectNotices::output)
}

dependencies {
  implementation(project(":lib_core"))
  implementation(project(":lib_ktv"))
  implementation(libs.activity)
  implementation(libs.appcompat)
  implementation(libs.core.ktx)
  implementation(libs.lifecycle.runtime)
  implementation(libs.recyclerview)
  implementation(libs.pager)
  implementation(libs.refresh)
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)
  implementation(libs.coroutines.android)

  implementation(libs.glide)
  implementation(libs.markdown.core)
  implementation(libs.markdown.tables)
  implementation(libs.markdown.strike)
  implementation(libs.markdown.images)
  implementation(libs.media3.exoplayer)

  implementation(libs.camerax.core)
  implementation(libs.camerax.camera2)
  implementation(libs.camerax.lifecycle)
  implementation(libs.camerax.view)
  implementation(libs.camerax.video)
  implementation(libs.zxing.core)

  // Pin the reviewed transitive profile installer archive.
  constraints {
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
  }

  testImplementation(libs.junit)
  androidTestImplementation(libs.junit)
  androidTestImplementation(libs.test.runner)
  androidTestImplementation(libs.test.core)
  // NotificationSessionTest exercises the actual service and inspects its scheduled jobs.
  androidTestImplementation(libs.work.runtime)
  androidTestImplementation(platform(libs.firebase.bom))
  androidTestImplementation(libs.firebase.messaging)
}
