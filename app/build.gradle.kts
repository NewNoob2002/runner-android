import com.wycstudios.runner.metadata.TelemetryVersionResolver
import java.io.File
import java.util.Locale
import java.util.Properties
import org.gradle.api.GradleException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

fun releaseSigningValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: keystoreProperties.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }

fun buildInput(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: (project.findProperty(propKey) as? String)?.trim()?.takeIf { it.isNotEmpty() }

fun javaStringLiteral(value: String): String = buildString {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(ch)
        }
    }
    append('"')
}

val releaseStorePath = releaseSigningValue("RUNNER_KEYSTORE_PATH", "storeFile")
val releaseStorePassword = releaseSigningValue("RUNNER_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = releaseSigningValue("RUNNER_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = releaseSigningValue("RUNNER_KEY_PASSWORD", "keyPassword")
val releaseStoreFile = releaseStorePath?.let { path ->
    val candidate = File(path)
    if (candidate.isAbsolute) candidate else rootProject.file(path)
}
val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.isFile &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

fun normalizeBuildSha(raw: String?): String? = raw
    ?.trim()
    ?.lowercase(Locale.US)
    ?.takeIf { Regex("^[0-9a-f]{7,40}$").matches(it) }
    ?.take(7)

val enableGithubUpdater = System.getenv("RUNNER_ENABLE_GITHUB_UPDATER")
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.toBooleanStrictOrNull()
    ?: (project.findProperty("enableGithubUpdater") as? String)?.trim()?.toBooleanStrictOrNull()
    ?: true

val releaseChannel = buildInput("RUNNER_RELEASE_CHANNEL", "releaseChannel") ?: "production"
if (releaseChannel != "production" && releaseChannel != "nightly") {
    throw GradleException(
        "Unsupported RUNNER_RELEASE_CHANNEL '$releaseChannel'. Expected 'production' or 'nightly'.",
    )
}

val buildStamp = buildInput("RUNNER_BUILD_STAMP", "buildStamp").orEmpty()
val buildSha = normalizeBuildSha(System.getenv("RUNNER_BUILD_SHA"))
    ?: normalizeBuildSha(project.findProperty("buildSha") as? String)
    ?: ""

android {
    namespace = "com.wycstudios.runner.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.newnoob.runnergt.android"
        minSdk = 31
        targetSdk = 37
        versionCode = System.getenv("RUNNER_VERSION_CODE")?.trim()?.toIntOrNull() ?: 1
        versionName = System.getenv("RUNNER_VERSION_NAME")?.trim()?.takeIf { it.isNotEmpty() } ?: "0.1.0"
        buildConfigField("boolean", "ENABLE_GITHUB_UPDATER", enableGithubUpdater.toString())
        buildConfigField("boolean", "ENABLE_HEARTBEAT", "false")
        buildConfigField("String", "RELEASE_CHANNEL", javaStringLiteral(releaseChannel))
        val telemetryVersion = TelemetryVersionResolver.resolve(
            buildInput("RUNNER_TELEMETRY_VERSION", "telemetryVersion"),
            versionName,
        )
        buildConfigField("String", "TELEMETRY_VERSION", javaStringLiteral(telemetryVersion))
        buildConfigField("String", "BUILD_STAMP", javaStringLiteral(buildStamp))
        buildConfigField("String", "BUILD_SHA", javaStringLiteral(buildSha))

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    sourceSets["test"].java.directories.add(rootProject.file("buildSrc/src/main/java").path)

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.window)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.curve25519.elisabeth)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

val ghostty = layout.buildDirectory.dir("ghostty")
abstract class BuildTerminalTask : Exec() {
    @get:OutputDirectory
    abstract val jni: DirectoryProperty
}

val buildTerminal = tasks.register<BuildTerminalTask>("buildTerminal") {
    inputs.files(rootProject.file("scripts/build-ghostty.sh"), fileTree("src/main/terminal/native"))
    jni.set(ghostty.map { it.dir("jni") })
    environment("ANDROID_HOME", androidComponents.sdkComponents.sdkDirectory.get().asFile)
    commandLine("bash", rootProject.file("scripts/build-ghostty.sh"), "android", ghostty.get().asFile)
}
androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildTerminal, BuildTerminalTask::jni)
}

val buildHostTerminal by tasks.registering(Exec::class) {
    dependsOn(buildTerminal)
    inputs.files(rootProject.file("scripts/build-ghostty.sh"), fileTree("src/main/terminal/native"))
    outputs.file(ghostty.map { it.file("host/${System.mapLibraryName("runner_vt")}") })
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine("bash", rootProject.file("scripts/build-ghostty.sh"), "host", ghostty.get().asFile)
}
tasks.withType<Test>().configureEach {
    dependsOn(buildHostTerminal)
    inputs.files(buildHostTerminal)
    systemProperty("java.library.path", ghostty.get().dir("host").asFile.absolutePath)
}
