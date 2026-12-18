package com.rohit.sifer.logic

import android.app.Notification
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class SiferNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "SiferNotifListener"
        private const val ALERT_COOLDOWN_MS = 1500L
    }

    private var lastAlertTimeMs = 0L
    private var activeRingtone: Ringtone? = null

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return

        // Ignore ongoing notifications (calls, media players, downloads) and group summaries (prevents double-ring)
        val notification = sbn.notification ?: return
        if (sbn.isOngoing || (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return
        }

        val packageName = sbn.packageName
        if (packageName == applicationContext.packageName) return

        val prefs = getSharedPreferences("sifer_prefs", Context.MODE_PRIVATE)
        val runtimePrefs = getSharedPreferences("sifer_runtime_prefs", Context.MODE_PRIVATE)
        val isServiceEnabled = prefs.getBoolean("service_enabled", true)
        val activeZones = runtimePrefs.getStringSet("active_zone_ids", emptySet()) ?: emptySet()
        val isDndRuleEnabled = prefs.getBoolean("rule_dnd", true)

        if (!isServiceEnabled || activeZones.isEmpty() || !isDndRuleEnabled) {
            return
        }

        val excludedApps = prefs.getStringSet("excluded_apps", emptySet()) ?: emptySet()
        if (excludedApps.contains(packageName)) {
            val now = System.currentTimeMillis()
            if (now - lastAlertTimeMs < ALERT_COOLDOWN_MS) return
            lastAlertTimeMs = now

            Log.d(TAG, "Notification from excluded app: $packageName. Bypassing silence.")
            triggerBypassAlert()
        }
    }

    private fun triggerBypassAlert() {
        try {
            activeRingtone?.stop()
            val notificationUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, notificationUri)
            if (ringtone != null) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtone.play()
                activeRingtone = ringtone
            }

            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }

            if (vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(500)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to trigger bypass alert: ${e.message}")
        }
    }
}
