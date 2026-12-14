package dev.david

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Keeps the process (and therefore the engine and its children) out of the reaper's way
 * while a turn is running, then gets out of the way. Nothing is kept alive when idle:
 * a permanently-running notification would be a lie about what the phone is doing.
 *
 * Layer 2 and 3 of resumability — a job ledger, and reconciling with the model after a
 * real kill — are not built yet. This only makes kills rare.
 */
class DavidService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Working", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
        }
        startForeground(NOTIFICATION_ID, notification())
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification =
        Notification
            .Builder(this, CHANNEL)
            .setContentTitle("David is working")
            .setContentText("You can leave the app; this keeps the job alive.")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        private const val CHANNEL = "working"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, DavidService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DavidService::class.java))
        }
    }
}
