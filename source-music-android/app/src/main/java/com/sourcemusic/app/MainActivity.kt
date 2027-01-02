package com.sourcemusic.app

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.sourcemusic.app.handoff.SongHandoff
import com.sourcemusic.app.ui.SourceMusicApp
import java.security.MessageDigest

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as SourceMusicApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EcoNotify.ensureChannels(this)
        askNotificationPermissionOnce()
        handleMusicIntent(intent)
        setContent { SourceMusicApp(container) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleMusicIntent(intent)
    }

    /** Accepts a cert-pinned song request from Great Source AI; playback starts after unlock. */
    private fun handleMusicIntent(intent: Intent?) {
        if (intent == null || intent.action != SongHandoff.ACTION) return
        val query = intent.getStringExtra(SongHandoff.EXTRA_QUERY).orEmpty().trim()
        val title = intent.getStringExtra(SongHandoff.EXTRA_TITLE).orEmpty().trim()
        val autoSave = intent.getBooleanExtra(SongHandoff.EXTRA_AUTOSAVE, true)
        val trusted = trustedSender(intent)
        intent.action = null
        if (query.isEmpty() || !trusted) return
        container.controller.receiveSongRequest(query, title, autoSave)
    }

    private fun trustedSender(intent: Intent): Boolean {
        val seen = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 34) {
            try { launchedFromPackage?.let { seen.add(it) } } catch (_: Throwable) {}
        }
        try { callingPackage?.let { seen.add(it) } } catch (_: Throwable) {}
        try {
            referrer?.takeIf { it.scheme == "android-app" }?.host?.let { seen.add(it) }
        } catch (_: Throwable) {}
        for (pkg in seen) {
            if (pkg == SongHandoff.GSAI_PACKAGE && certMatches(pkg)) return true
        }
        if (seen.isEmpty()) {
            val named = intent.getStringExtra(SongHandoff.EXTRA_SOURCE)
            if (named == SongHandoff.GSAI_PACKAGE && certMatches(named)) return true
        }
        return false
    }

    private fun certMatches(pkg: String): Boolean {
        return try {
            val pm = packageManager
            val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= 28) {
                val pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val si = pi.signingInfo ?: return false
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
            }
            if (sigs.isNullOrEmpty()) return false
            val current = sigs.last()
            val digest = MessageDigest.getInstance("SHA-256").digest(current.toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }
            hex == SongHandoff.GSAI_CERT
        } catch (_: Throwable) {
            false
        }
    }

    /** Ask once, with a clear reason, on Android 13+. Core features work if denied. */
    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("source_music_ui", MODE_PRIVATE)
        if (prefs.getBoolean("notification_rationale_shown", false)) return
        prefs.edit().putBoolean("notification_rationale_shown", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Playback notifications")
            .setMessage(
                "Source Music uses notifications for playback controls, saved items and error alerts. " +
                    "You can turn them off later. Core features still work if you say no.",
            )
            .setPositiveButton("Allow") { _, _ -> EcoNotify.requestPermission(this) }
            .setNegativeButton("Not now", null)
            .show()
    }
}
