package com.sourcemusic.app

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.sourcemusic.app.ui.SourceMusicApp

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as SourceMusicApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EcoNotify.ensureChannels(this)
        askNotificationPermissionOnce()
        setContent { SourceMusicApp(container) }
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
