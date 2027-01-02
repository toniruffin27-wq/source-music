import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Build-time config: environment variables win, then local.properties (git-ignored). Never commit key values.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun cfg(key: String, default: String = ""): String =
    (System.getenv(key)?.takeIf { it.isNotBlank() } ?: localProps.getProperty(key) ?: default)
        .replace("\"", "")

// Release signing: shared Source ecosystem key from environment variables (CI/local),
// or a git-ignored keystore.properties. No key = unsigned release APK, never debug-signed.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)?.takeIf { it.isNotBlank() }
val signingStoreFile = signingValue("SIGNING_KEYSTORE", "storeFile")
val signingStorePassword = signingValue("SIGNING_STORE_PASSWORD", "storePassword")
val signingKeyAlias = signingValue("SIGNING_KEY_ALIAS", "keyAlias")
val signingKeyPassword = signingValue("SIGNING_KEY_PASSWORD", "keyPassword") ?: signingStorePassword
val hasReleaseSigning = listOf(signingStoreFile, signingStorePassword, signingKeyAlias, signingKeyPassword).all { !it.isNullOrBlank() }

android {
    namespace = "com.sourcemusic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sourcemusic.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SENTRY_DSN", "\"${cfg("SENTRY_DSN")}\"")
        // Optional build-time default for YouTube search (CI secret; blank when unset).
        // A key entered in Settings always wins. Playback uses the official IFrame Player.
        buildConfigField("String", "DEFAULT_YOUTUBE_API_KEY", "\"${cfg("YOUTUBE_DATA_API_KEY")}\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(signingStoreFile!!)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets["main"].assets.srcDirs("src/main/assets", "../../legal")
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Native playback engine with Media3 ExoPlayer. The official IFrame Player is the fallback.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
    // MediaSession + media-style notification controls.
    implementation("androidx.media:media:1.7.0")

    // Native audio extraction + FFmpeg (GPL-3.0; see LICENSE and legal/THIRD_PARTY_TERMS.md).
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    // Encrypted key, PAT, AI, AudD and backup-code storage
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Network + images
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Crash reporting only (config-gated; inert without SENTRY_DSN). No ads, no analytics.
    implementation("io.sentry:sentry-android:7.19.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit-ktx:1.2.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")

    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

// Robolectric's Android runtime jar is fetched by Gradle (cached, retried) instead of Robolectric's own downloader,
// which failed on CI runners; tests then run Robolectric in offline mode against that jar.
// Two configurations on purpose: one configuration holding both versions would let
// Gradle conflict resolution silently keep only the newer jar.
val robolectricSdk34: Configuration by configurations.creating { isTransitive = false }
val robolectricSdk35: Configuration by configurations.creating { isTransitive = false }
dependencies {
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    robolectricSdk35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
val prepareRobolectricJars by tasks.registering(Copy::class) {
    from(robolectricSdk34)
    from(robolectricSdk35)
    into(layout.buildDirectory.dir("robolectric-jars"))
}
// A release build must fail clearly when signing secrets are absent.
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any { task ->
        task.project == project && task.name.contains("release", ignoreCase = true) &&
            listOf("assemble", "bundle", "package", "sign").any { task.name.contains(it, ignoreCase = true) }
    }
    if (wantsRelease && !hasReleaseSigning) {
        throw GradleException("Release signing secrets are missing. Set SIGNING_KEYSTORE, SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS and SIGNING_KEY_PASSWORD.")
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricJars)
    systemProperty("robolectric.offline", "true")
    val jarDir = layout.buildDirectory.dir("robolectric-jars")
    doFirst {
        val files = jarDir.get().asFile.listFiles()?.toList().orEmpty()
        files.forEach { println("ROBOLECTRIC_JAR ${it.name} ${it.length()} isFile=${it.isFile}") }
        check(files.size >= 2) { "Robolectric runtime jars missing in ${jarDir.get().asFile}" }
    }
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath)
}
