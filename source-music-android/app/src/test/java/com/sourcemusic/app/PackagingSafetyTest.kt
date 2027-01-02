package com.sourcemusic.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the security, manifest, and version contract for both platforms without needing a device. */
class PackagingSafetyTest {
    private fun repoRoot(): File {
        var root = File(System.getProperty("user.dir")!!).absoluteFile
        while (!File(root, "source-music-android").isDirectory && root.parentFile != null) root = root.parentFile!!
        assertTrue("repo root not found from " + System.getProperty("user.dir"), File(root, "source-music-android").isDirectory)
        return root
    }

    @Test fun androidManifestHasOnlyMinimumPermissionsAndLoopbackCleartext() {
        val root = repoRoot()
        val manifest = File(root, "source-music-android/app/src/main/AndroidManifest.xml").readText()
        for (p in listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
            "android.permission.RECORD_AUDIO",
        )) {
            assertTrue("missing permission $p", manifest.contains("android:name=\"$p\""))
        }
        for (bad in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "REQUEST_INSTALL_PACKAGES", "QUERY_ALL_PACKAGES")) {
            assertFalse("unexpected broad permission $bad", manifest.contains(bad))
        }
        assertTrue(manifest.contains("android:usesCleartextTraffic=\"false\""))
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
        assertTrue(manifest.contains("android:name=\".playback.PlaybackService\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"mediaPlayback\""))
        assertFalse(manifest.contains("usesCleartextTraffic=\"true\""))

        val nsc = File(root, "source-music-android/app/src/main/res/xml/network_security_config.xml").readText()
        assertTrue(nsc.contains("<base-config cleartextTrafficPermitted=\"false\""))
        assertTrue(nsc.contains(">127.0.0.1<"))
        assertTrue(nsc.contains(">localhost<"))
        assertTrue(nsc.contains("cleartextTrafficPermitted=\"true\""))
    }

    @Test fun androidAndIosVersionsAgree() {
        val root = repoRoot()
        val gradle = File(root, "source-music-android/app/build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 4"))
        assertTrue(gradle.contains("versionName = \"0.4.0\""))
        val ios = File(root, "source-music-ios/project.yml").readText()
        assertTrue(ios.contains("MARKETING_VERSION: \"0.4.0\""))
        assertTrue(ios.contains("CURRENT_PROJECT_VERSION: \"4\""))
        val androidUi = File(root, "source-music-android/app/src/main/java/com/sourcemusic/app/ui/SourceMusicApp.kt").readText()
        assertTrue(androidUi.contains("BuildConfig.VERSION_NAME"))
        val iosUi = File(root, "source-music-ios/SourceMusic/UI/Screens.swift").readText()
        assertTrue(iosUi.contains("CFBundleShortVersionString"))
    }

    @Test fun iosConfigReferencesOnlyYouTubeSearchKeyAndKeepsBackgroundAudio() {
        val root = repoRoot()
        val base = File(root, "source-music-ios/Config/Base.xcconfig").readText()
        assertTrue(base.contains("YOUTUBE_DATA_API_KEY"))
        assertFalse(base.contains("SOUNDCLOUD"))
        assertFalse(base.contains("JAMENDO"))
        val project = File(root, "source-music-ios/project.yml").readText()
        assertTrue(project.contains("UIBackgroundModes: [audio]"))
        assertTrue(project.contains("DefaultYouTubeAPIKey: $(YOUTUBE_DATA_API_KEY)"))
        assertFalse(project.contains("DefaultJamendoClientID"))
    }
}
