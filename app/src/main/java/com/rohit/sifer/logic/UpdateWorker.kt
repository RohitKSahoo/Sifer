package com.rohit.sifer.logic

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rohit.sifer.MainActivity
import com.rohit.sifer.R

class UpdateWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val updateManager = UpdateManager(applicationContext)
        val updateInfo = updateManager.checkForUpdates(force = true)

        if (updateInfo.hasUpdate &&
            updateInfo.latestVersion != updateManager.getSkippedVersion() &&
            updateInfo.latestVersion != updateManager.getNotifiedVersion()
        ) {
            showUpdateNotification(updateInfo.latestVersion)
            updateManager.markNotified(updateInfo.latestVersion)
        }

        return Result.success()
    }

    private fun showUpdateNotification(version: String) {
        val channelId = "app_updates"
        val notificationId = 9999

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("trigger_update_check", true)
        }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when a new version of Sifer is available"
            }
            val notificationManager =
                applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle("Sifer Update Available")
            .setContentText("Version v$version is ready to install.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
            }
        } catch (_: SecurityException) {
            // Ignore permission issues
        }
    }
}
