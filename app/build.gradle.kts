import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.konan.properties.Properties
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.detekt)
    id("org.jetbrains.kotlin.plugin.compose") version libs.versions.kotlin.get()
    id("jacoco")
}

// --- scrcpy-server (call recording) ---
// scrcpy-server is a prebuilt binary from scrcpy (Genymobile, Apache-2.0). The approach of running it
// through Shizuku comes from ShizuCallRecorder (kitsumed, GPL-3.0 with additional terms). See NOTICE.
//
// Per flavor:
//  - core  (F-Droid): NOT bundled and NEVER downloaded. downloadScrcpyServer is not part of any core
//                     task graph, so the build makes no network request. The user imports the file at
//                     runtime; the app checks it against SCRCPY_SERVER_SHA256 before using it.
//  - foss  (GitHub "bundled" APK) and gplay: downloaded once, SHA-256 verified, bundled as an asset.
// BuildConfig.SCRCPY_BUNDLED tells the app which case applies.
// The version is pinned in libs.versions.toml (latest scrcpy release) together with its SHA-256 below,
// taken from the release's SHA256SUMS.txt. Bump both together when scrcpy releases a new version.
val scrcpyVersion = libs.versions.scrcpy.get()
val scrcpyServerUrl = "https://github.com/Genymobile/scrcpy/releases/download/v$scrcpyVersion/scrcpy-server-v$scrcpyVersion"
val scrcpyServerSha256 = "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536"
val scrcpyServerAssetName = "scrcpy-server"
val scrcpyDownloadDir = layout.buildDirectory.dir("generated/scrcpy/assets")

abstract class DownloadAssetTask : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:Input
    abstract val assetName: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val targetFile = outputDir.get().file(assetName.get()).asFile
        if (targetFile.exists() && calculateSha256(targetFile).equals(sha256.get(), ignoreCase = true)) {
            logger.info("${assetName.get()} is up to date.")
            return
        }

        targetFile.parentFile.mkdirs()
        logger.lifecycle("Downloading ${assetName.get()}...")
        URI(url.get()).toURL().openStream().use { input ->
            targetFile.outputStream().use { output -> input.copyTo(output) }
        }

        val actualHash = calculateSha256(targetFile)
        if (!actualHash.equals(sha256.get(), ignoreCase = true)) {
            targetFile.delete()
            throw GradleException("SHA-256 mismatch for ${assetName.get()}: expected ${sha256.get()} but got $actualHash")
        }
    }

    private fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var bytesRead = input.read(buffer)
            while (bytesRead != -1) {
                digest.update(buffer, 0, bytesRead)
                bytesRead = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

val downloadScrcpyServer = tasks.register<DownloadAssetTask>("downloadScrcpyServer") {
    url.set(scrcpyServerUrl)
    sha256.set(scrcpyServerSha256)
    assetName.set(scrcpyServerAssetName)
    outputDir.set(scrcpyDownloadDir)
}
// --- end of scrcpy-server block ---

val keystorePropertiesFile: File = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

val localPropertiesFile: File = rootProject.file("local.properties")
val localPropertiesMap: Map<String, String> = if (localPropertiesFile.exists()) {
    localPropertiesFile.readText(Charsets.UTF_8)
        .removePrefix("\uFEFF")
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
        .associate { line ->
            val idx = line.indexOf('=')
            val k = line.substring(0, idx).trim()
            val v = line.substring(idx + 1).trim()
            k to v
        }
} else {
    emptyMap()
}

fun escapeBuildConfigLiteral(value: String?): String {
    val clean = (value ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$clean\""
}

val stripApiKeys: Boolean = providers.gradleProperty("stripApiKeys").orNull?.toBoolean() == true

val debugGeminiKey: String = if (stripApiKeys) {
    ""
} else {
    localPropertiesMap["GEMINI_API_KEY"]
        ?: System.getenv("GEMINI_API_KEY")
        ?: ""
}
val debugGroqKey: String = if (stripApiKeys) {
    ""
} else {
    localPropertiesMap["GROQ_API_KEY"]
        ?: System.getenv("GROQ_API_KEY")
        ?: ""
}

fun hasSigningVars(): Boolean {
    return providers.environmentVariable("SIGNING_KEY_ALIAS").orNull != null
            && providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull != null
            && providers.environmentVariable("SIGNING_STORE_FILE").orNull != null
            && providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull != null
}

base {
    val versionCode = project.property("VERSION_CODE").toString().toInt()
    archivesName = "callpilot-$versionCode"
}

android {
    compileSdk = project.libs.versions.app.build.compileSDKVersion.get().toInt()

    defaultConfig {
        applicationId = project.property("APP_ID").toString()
        minSdk = project.libs.versions.app.build.minimumSDK.get().toInt()
        targetSdk = project.libs.versions.app.build.targetSDK.get().toInt()
        versionName = project.property("VERSION_NAME").toString()
        versionCode = project.property("VERSION_CODE").toString().toInt()

        buildConfigField("String", "SCRCPY_VERSION", "\"$scrcpyVersion\"")
        buildConfigField("String", "SCRCPY_SERVER_SHA256", "\"$scrcpyServerSha256\"")
        buildConfigField("String", "SCRCPY_SERVER_ASSET_NAME", "\"$scrcpyServerAssetName\"")
        buildConfigField("boolean", "SCRCPY_BUNDLED", "true")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            register("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        } else if (hasSigningVars()) {
            register("release") {
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
                storeFile = file(providers.environmentVariable("SIGNING_STORE_FILE").get())
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
            }
        } else {
            logger.warn("Warning: No signing config found. Build will be unsigned.")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
        aidl = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "DEBUG_GEMINI_API_KEY", escapeBuildConfigLiteral(debugGeminiKey))
            buildConfigField("String", "DEBUG_GROQ_API_KEY", escapeBuildConfigLiteral(debugGroqKey))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("String", "DEBUG_GEMINI_API_KEY", "\"\"")
            buildConfigField("String", "DEBUG_GROQ_API_KEY", "\"\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists() || hasSigningVars()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    flavorDimensions.add("variants")
    productFlavors {
        register("core") {
            // F-Droid build: no prebuilt scrcpy-server in the APK (see the scrcpy block at the top).
            buildConfigField("boolean", "SCRCPY_BUNDLED", "false")
        }
        register("foss")
        register("gplay")
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
    }

    compileOptions {
        val currentJavaVersionFromLibs =
            JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    dependenciesInfo {
        includeInApk = false
    }

    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
    }

    namespace = project.property("APP_ID").toString()

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("javax.net.ssl.trustStoreType", "Windows-ROOT")
            it.extensions.configure(JacocoTaskExtension::class.java) {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        lintConfig = rootProject.file("lint.xml")
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

// Bundle the downloaded scrcpy-server as a generated asset, except for core (F-Droid): core variants
// never reference downloadScrcpyServer, so it is never scheduled for them.
androidComponents {
    onVariants { variant ->
        if (variant.flavorName != "core") {
            variant.sources.assets?.addGeneratedSourceDirectory(
                downloadScrcpyServer,
                DownloadAssetTask::outputDir
            )
        }
    }
}

detekt {
    baseline = file("detekt-baseline.xml")
    config.setFrom("$rootDir/detekt.yml")
    buildUponDefaultConfig = true
    allRules = false
}

dependencies {
    implementation(libs.fossify.commons)
    implementation(libs.ezvcard)
    implementation(libs.indicator.fast.scroll)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.eventbus)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.80")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.80")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    if (file("libs/sherpa-onnx-static-link-onnxruntime-2.0.3.aar").exists()) {
        implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.3.aar"))
    }
    detektPlugins(libs.compose.detekt)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("io.mockk:mockk:1.13.13")

    // Jetpack Compose dependencies for Relay UI
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation(platform("androidx.compose:compose-bom:2024.09.03"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation(platform("androidx.compose:compose-bom:2024.09.03"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

configurations.configureEach {
    if (name.contains("UnitTest")) {
        exclude(group = "org.conscrypt", module = "conscrypt-android")
    }
}

jacoco {
    toolVersion = "0.8.12"
}

tasks.register<JacocoReport>("jacocoCoreDebugUnitTestReport") {
    dependsOn("testCoreDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val excludes = listOf(
        "**/R.class",
        "**/R\$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
        "**/databinding/*.*",
        "**/BR.class",
        "android/**/*.*",
        "**/*\$Companion*.*",
        "**/*ComposableSingletons*.*",
    )
    val kotlinClasses = fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/coreDebug")) {
        exclude(excludes)
    }
    val javaClasses = fileTree(layout.buildDirectory.dir("intermediates/javac/coreDebug/compileCoreDebugJavaWithJavac/classes")) {
        exclude(excludes)
    }
    classDirectories.setFrom(files(kotlinClasses, javaClasses))
    sourceDirectories.setFrom(files("src/main/kotlin"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include("outputs/unit_test_code_coverage/coreDebugUnitTest/testCoreDebugUnitTest.exec", "jacoco/testCoreDebugUnitTest.exec")
        }
    )
}

