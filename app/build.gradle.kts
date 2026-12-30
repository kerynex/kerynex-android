import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val kerynexLocalProperties = Properties().apply {
    rootProject.file("local.properties")
        .takeIf { it.isFile }
        ?.inputStream()
        ?.use(::load)
}

fun kerynexProperty(gradleName: String, environmentName: String) =
    providers.gradleProperty(gradleName)
        .orElse(providers.environmentVariable(environmentName))
        .let { provider ->
            kerynexLocalProperties.getProperty(gradleName)?.let(provider::orElse) ?: provider
        }

fun String.toBuildConfigString(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val releaseStoreFile = kerynexProperty("kerynex.releaseStoreFile", "KERYNEX_RELEASE_STORE_FILE")
val releaseStorePassword = kerynexProperty("kerynex.releaseStorePassword", "KERYNEX_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = kerynexProperty("kerynex.releaseKeyAlias", "KERYNEX_RELEASE_KEY_ALIAS")
val releaseKeyPassword = kerynexProperty("kerynex.releaseKeyPassword", "KERYNEX_RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { it.isPresent && it.get().isNotBlank() }

android {
    namespace = "io.github.kerynex.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.kerynex.android"
        minSdk = 26
        targetSdk = 36
        val releaseVersion = providers.environmentVariable("KERYNEX_RELEASE_VERSION").orElse("0.1.0").get()
        val parts = releaseVersion.split(".").map { it.toInt() }
        require(parts.size == 3 && parts[0] in 0..2099 && parts.drop(1).all { it in 0..999 }) {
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
            .orElse(defaultApiBaseUrl.trimEnd('/').replaceFirst("http", "ws") + "/ws")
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
        firebaseResources.forEach { (name, value) ->
            value.orNull?.takeIf { it.isNotBlank() }?.let { resValue("string", name, it) }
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
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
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
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    @TaskAction
    fun collect() {
        val directory = output.dir("third-party").get().asFile
        directory.deleteRecursively()
        check(directory.mkdirs())
        val sources = materials.get().asFile
        val catalog = mutableMapOf<String, Pair<String, String>>()
        sources.resolve("runtime.tsv").forEachLine { row ->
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
        archives.forEach { file ->
            val hash = digest(file.readBytes())
            val (module, policy) = checkNotNull(catalog[hash]) {
                "Review ${file.name} ($hash) and update app/notices/runtime.tsv"
            }
            ZipFile(file).use { zip ->
                val notices = zip.entries().asSequence().filter { !it.isDirectory && standalone.matches(it.name) }.toList()
                for (entry in notices) add(module, zip.getInputStream(entry).use { it.readBytes() })
                when (policy) {
                    "archive" -> check(notices.isNotEmpty()) { "Missing archive notices for $module" }
                    "apache" -> add(module, sources.resolve("Apache-2.0.txt").readBytes())
                    "protobuf" -> add(module, sources.resolve("protobuf.txt").readBytes())
                    "android-sdk" -> add(module, "Android Software Development Kit License\nhttps://developer.android.com/studio/terms.html".encodeToByteArray())
                    "ml-kit" -> add(module, "ML Kit Terms of Service\nhttps://developers.google.com/ml-kit/terms".encodeToByteArray())
                    "camera" -> {
                        check(notices.isNotEmpty())
                        val license = sources.resolve("libyuv.txt").readBytes()
                        add(module, license)
                        add("libyuv (CameraX)", license)
                    }
                    else -> error("Unknown notice source for $module")
                }
                val index = zip.getEntry("third_party_licenses.json")
                val content = zip.getEntry("third_party_licenses.txt")
                if (index == null && content == null) return@use
                check(index != null && content != null) { "Incomplete notices in ${file.name}" }
                val labels = zip.getInputStream(index).use { JsonSlurper().parse(it, "UTF-8") as Map<*, *> }
                val bytes = zip.getInputStream(content).use { it.readBytes() }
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
        check(entries.isNotEmpty()) { "No runtime notices found" }
        directory.resolve("index.tsv").writeText(entries.joinToString("\n", postfix = "\n"))
    }
}

androidComponents.onVariants { variant ->
    val dependencies = variant.runtimeConfiguration.incoming.artifactView {
        componentFilter { it is ModuleComponentIdentifier }
    }.files
    val task = tasks.register<CollectNotices>("collect${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
        archives.from(dependencies)
        materials.set(layout.projectDirectory.dir("notices"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(task, CollectNotices::output)
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":protocol"))

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)

    // Activity & Core
    implementation(libs.activity.compose)
    implementation(libs.appcompat)
    implementation(libs.core.ktx)

    // Navigation
    implementation(libs.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation)

    // Lifecycle
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)

    // Image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.telephoto.zoomable)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.markdown.renderer.coil3)

    // Audio and video playback
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui.compose.material3)

    // Coroutines
    implementation(libs.coroutines.android)

    // Persistence and background work
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.installations)

    // CameraX + ML Kit (QR scanning)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.testing)
    testImplementation(libs.work.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.room.testing)
    debugImplementation(libs.compose.test.manifest)
}
