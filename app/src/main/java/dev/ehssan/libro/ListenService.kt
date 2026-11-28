package dev.ehssan.libro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/** Keeps the app alive while a book is being read aloud (so it continues with the screen off). */
class ListenService : Service() {
    companion object {
        fun start(c: Context, id: String, title: String) {
            try {
                c.startForegroundService(Intent(c, ListenService::class.java).putExtra("id", id).putExtra("title", title))
            } catch (e: Exception) {
            }
        }

        fun stop(c: Context) {
            try {
                c.stopService(Intent(c, ListenService::class.java))
            } catch (e: Exception) {
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, sid: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("listen", getString(R.string.listen_notif), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, ReaderActivity::class.java).putExtra("id", i?.getStringExtra("id") ?: "")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, "listen")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.listen_notif))
            .setContentText(i?.getStringExtra("title") ?: "")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        return START_NOT_STICKY
    }
}
