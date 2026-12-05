package com.abn3li.telemusic.repository

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.abn3li.telemusic.AppActivity
import com.abn3li.telemusic.TgMusicApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps a library backup or restore running when you leave the app, with a notification. The
 * work itself runs in [LibraryBackup]; this service only holds the app in the foreground while it
 * runs (so Android doesn't stop it halfway) and follows its status. When it ends, the notification
 * shows how it went and the service stops. It exists only during a backup or restore.
 */
class BackupService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val backup = (application as TgMusicApp).libraryBackup
        ServiceCompat.startForeground(
            this, PROGRESS_ID, progressNotification(backup.status.value.restore),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        if (watchJob == null) {
            watchJob = scope.launch {
                backup.status.collect { status ->
                    if (status.working) {
                        notificationManager().notify(PROGRESS_ID, progressNotification(status.restore))
                    } else {
                        val title = when {
                            status.restore && status.failed -> "Restore didn't finish"
                            status.restore -> "Library restored"
                            status.failed -> "Backup didn't finish"
                            else -> "Library backed up"
                        }
                        finish(title, status.message)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Swaps the progress notification for the result and stops. */
    private fun finish(title: String, text: String?) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (text != null) {
            notificationManager().notify(
                RESULT_ID,
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(openApp())
                    .setAutoCancel(true)
                    .build()
            )
        }
        watchJob?.cancel()
        stopSelf()
    }

    private fun progressNotification(restore: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(if (restore) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload)
            .setContentTitle(if (restore) "Restoring your library…" else "Backing up your library…")
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openApp())
            .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager().createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Library backup", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "library_backup"
        private const val PROGRESS_ID = 53
        private const val RESULT_ID = 54

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, BackupService::class.java))
        }
    }
}
