package com.sourcemusic.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * The only place that creates Source Music notification channels. Channel ids and importance follow
 * the shared ecosystem contract: status/start/completion, high-importance issues, and low-importance playback.
 */
object EcoNotify {
    const val CHANNEL_STATUS = "source_status"
    const val CHANNEL_ISSUES = "ecosystem_issues"
    const val CHANNEL_PLAYBACK = "playback"
    const val REQUEST_POST_NOTIFICATIONS = 7301

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Source status", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Starts, saves and finishes"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ISSUES, "Ecosystem issues", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Warnings and errors from Source Music"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PLAYBACK, "Playback", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Playback controls and now playing"
                setShowBadge(false)
            },
        )
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun builder(context: Context, channel: String, title: String, text: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setColor(0xFFD4AF37.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)

    @SuppressLint("MissingPermission")
    fun status(context: Context, id: Int, title: String, text: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        NotificationManagerCompat.from(context).notify(id, builder(context, CHANNEL_STATUS, title, text).build())
    }

    @SuppressLint("MissingPermission")
    fun issue(context: Context, id: Int, title: String, text: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val n = builder(context, CHANNEL_ISSUES, title, text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun requestPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 33 && !canPost(activity)) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_POST_NOTIFICATIONS)
        }
    }
}
