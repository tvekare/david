package dev.david

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * One notification per finished background chat, replaced in place and cleared when you
 * open it. Silent by default; sound is a separate channel because Android channel
 * importance cannot be changed after creation.
 */
object Notifications {
    private const val CHANNEL_SILENT = "answers"
    private const val CHANNEL_SOUND = "answers_sound"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_SILENT) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_SILENT, "Answers", NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(true) },
            )
        }
        if (manager.getNotificationChannel(CHANNEL_SOUND) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_SOUND, "Answers with sound", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    fun finished(
        context: Context,
        title: String,
        sessionPath: String,
        sound: Boolean,
    ) {
        ensureChannels(context)
        val open =
            PendingIntent.getActivity(
                context,
                id(sessionPath),
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SESSION, sessionPath)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            Notification
                .Builder(context, if (sound) CHANNEL_SOUND else CHANNEL_SILENT)
                .setContentTitle(title)
                .setContentText("Ready when you are.")
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()

        context.getSystemService(NotificationManager::class.java).notify(id(sessionPath), notification)
    }

    fun clear(
        context: Context,
        sessionPath: String,
    ) {
        context.getSystemService(NotificationManager::class.java).cancel(id(sessionPath))
    }

    private fun id(sessionPath: String): Int = sessionPath.hashCode()
}
