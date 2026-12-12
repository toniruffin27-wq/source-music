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

// Optional local release signing (Kate signs locally). Absent file = unsigned release APK.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.sourcemusic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sourcemusic.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SENTRY_DSN", "\"${cfg("SENTRY_DSN")}\"")
        // Default API keys injected at build time (CI passes repository secrets; blank when unset).
        // A key entered in API Keys & Settings always wins.
        buildConfigField("String", "DEFAULT_YOUTUBE_API_KEY", "\"${cfg("YOUTUBE_DATA_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_JAMENDO_CLIENT_ID", "\"${cfg("JAMENDO_CLIENT_ID")}\"")
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.media3.common.util.UnstableApi")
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

    // Native playback for SoundCloud / Jamendo / offline files (YouTube plays only in the embedded IFrame Player)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")

    // Encrypted API key storage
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
