package com.rohit.sifer.logic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Task
import com.rohit.sifer.MainActivity
import com.rohit.sifer.R
import com.rohit.sifer.data.AppDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.coroutines.resume

/**
 * Extension to convert GMS Task to Coroutine.
 */
suspend fun <T> Task<T>.awaitResult(): T? = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (task.isSuccessful) {
            continuation.resume(task.result)
        } else {
            continuation.resume(null)
        }
    }
}

class ActionEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val zoneDao = AppDatabase.getDatabase(appContext).zoneDao()
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(appContext)
    
    private val prefs: SharedPreferences = appContext.getSharedPreferences("sifer_prefs", Context.MODE_PRIVATE)
    private val runtimePrefs: SharedPreferences = appContext.getSharedPreferences("sifer_runtime_prefs", Context.MODE_PRIVATE)

    private val CHANNEL_ID = "sifer_protection_channel"
    private val ALERT_CHANNEL_ID = "sifer_priority_alerts_v2" 

    companion object {
        private val lock = Any()
    }

    suspend fun enterZone(zoneId: String) = withContext(Dispatchers.IO) {
        if (!isServiceEnabled()) return@withContext

        val zoneIdInt = zoneId.toIntOrNull()
        if (zoneIdInt != null) {
            val zone = zoneDao.getZoneById(zoneIdInt)
            if (zone == null || !zone.isEnabled) {
                Log.d("ActionEngine", "Ignoring enterZone for deleted or disabled zone: $zoneId")
                return@withContext
            }
        }

        var shouldNotifyEntry = false
        synchronized(lock) {
            val activeZones = getActiveZones().toMutableSet()
            if (activeZones.add(zoneId)) {
                saveActiveZones(activeZones)

                if (activeZones.size == 1) {
                    saveCurrentState()
                }
                shouldNotifyEntry = true
            }
        }

        if (shouldNotifyEntry) {
            // Show notification FIRST so user is alerted before DND silences system
            showEntryNotificationSync(zoneId)
            synchronized(lock) {
                applyRules()
            }
        }
        updateStatusNotification()
    }

    suspend fun exitZone(zoneId: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val activeZones = getActiveZones().toMutableSet()
            if (activeZones.remove(zoneId)) {
                saveActiveZones(activeZones)

                if (activeZones.isEmpty()) {
                    restoreToDefaultRing()
                    showExitNotification()
                } else {
                    applyRules()
                }
            }
        }
        updateStatusNotification()
    }

    fun stopServiceManually() {
        synchronized(lock) {
            saveActiveZones(emptySet())
            restoreToDefaultRing()
        }
        notificationManager.cancel(1001)
    }

    @SuppressLint("MissingPermission")
    fun refreshCurrentState() {
        if (!isServiceEnabled()) {
            notificationManager.cancel(1001)
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            refreshCurrentStateSync()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun refreshCurrentStateSync() {
        if (!isServiceEnabled()) {
            notificationManager.cancel(1001)
            return
        }

        validateActiveZones()
        try {
            val location = fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).awaitResult()
                ?: fusedLocationClient.lastLocation.awaitResult()

            if (location != null) {
                checkProximityToZones(location)
            }
        } catch (e: Exception) {
            Log.e("ActionEngine", "Proximity check failed: ${e.message}")
        }

        withContext(Dispatchers.Main) {
            val activeZones = getActiveZones()
            if (activeZones.isNotEmpty()) {
                applyRules()
            } else {
                restoreToDefaultRing()
            }
            updateStatusNotification()
        }
    }

    suspend fun processLocation(location: Location) {
        if (!isServiceEnabled()) return
        validateActiveZones()
        checkProximityToZones(location)
        withContext(Dispatchers.Main) {
            val activeZones = getActiveZones()
            if (activeZones.isNotEmpty()) {
                applyRules()
            } else {
                restoreToDefaultRing()
            }
            updateStatusNotification()
        }
    }

    private suspend fun showEntryNotificationSync(zoneId: String) {
        val zone = zoneId.toIntOrNull()?.let { zoneDao.getZoneById(it) }
        val havenName = zone?.name ?: "Haven"

        val dndRule = prefs.getBoolean("rule_dnd", true)
        val vibrateRule = prefs.getBoolean("rule_vibrate", false)

        val modeText = when {
            dndRule -> "silenced"
            vibrateRule -> "set to vibrate"
            else -> "active"
        }

        sendAlertNotification(
            title = "Entered $havenName",
            text = "Your phone is now $modeText.",
            notificationId = 2001
        )
    }

    private fun showEntryNotification(zoneId: String) {
        CoroutineScope(Dispatchers.IO).launch {
            showEntryNotificationSync(zoneId)
        }
    }

    private fun showExitNotification() {
        sendAlertNotification(
            title = "Left Haven",
            text = "Settings restored. Your phone is back to normal.",
            notificationId = 2002
        )
    }

    private fun hasPostNotificationsPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun sendAlertNotification(title: String, text: String, notificationId: Int = 2001) {
        if (!hasPostNotificationsPermission()) {
            Log.w("ActionEngine", "Cannot post notification: POST_NOTIFICATIONS permission missing")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Haven Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical alerts for Haven transitions"
                enableLights(true)
                enableVibration(true)
                setShowBadge(true)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }

        val intent = Intent(appContext, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            appContext, 
            99,
            intent, 
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(appContext, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(notificationId, notification)
    }

    private suspend fun checkProximityToZones(currentLocation: Location) {
        val allZones = zoneDao.getEnabledZonesOnce()
        val enabledZones = allZones
        
        synchronized(lock) {
            val activeZones = getActiveZones().toMutableSet()
            var changed = false

            enabledZones.forEach { zone ->
                val results = FloatArray(1)
                Location.distanceBetween(
                    currentLocation.latitude, currentLocation.longitude,
                    zone.latitude, zone.longitude,
                    results
                )
                val distance = results[0]

                if (distance <= zone.radius) {
                    if (activeZones.add(zone.id.toString())) {
                        changed = true
                        showEntryNotification(zone.id.toString())
                    }
                } else {
                    if (activeZones.remove(zone.id.toString())) {
                        changed = true
                        if (activeZones.isEmpty()) showExitNotification()
                    }
                }
            }

            if (changed) {
                saveActiveZones(activeZones)
                if (activeZones.isNotEmpty() && !runtimePrefs.getBoolean("is_managing_audio", false)) {
                    saveCurrentState()
                }
            }
        }
    }

    private suspend fun validateActiveZones() {
        val cachedActiveIds = getActiveZones()
        if (cachedActiveIds.isEmpty()) return

        val validActiveIds = mutableSetOf<String>()
        
        cachedActiveIds.forEach { id ->
            val zoneIdInt = id.toIntOrNull()
            if (zoneIdInt != null) {
                val zone = zoneDao.getZoneById(zoneIdInt)
                if (zone != null && zone.isEnabled) {
                    validActiveIds.add(id)
                }
            }
        }

        if (validActiveIds.size != cachedActiveIds.size) {
            synchronized(lock) {
                saveActiveZones(validActiveIds)
            }
        }
    }

    private fun applyRules() {
        val dndRule = prefs.getBoolean("rule_dnd", true)
        val vibrateRule = prefs.getBoolean("rule_vibrate", false)
        val mediaMuteRule = prefs.getBoolean("rule_media_mute", false)

        val hasDndAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationManager.isNotificationPolicyAccessGranted
        } else true

        if (hasDndAccess) {
            try {
                when {
                    dndRule -> audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                    vibrateRule -> audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    runtimePrefs.getBoolean("is_managing_audio", false) -> {
                        val savedRinger = runtimePrefs.getInt("saved_ringer_mode", AudioManager.RINGER_MODE_NORMAL)
                        audioManager.ringerMode = savedRinger
                        if (savedRinger == AudioManager.RINGER_MODE_NORMAL) {
                            val savedRingVol = runtimePrefs.getInt(
                                "saved_ring_volume",
                                audioManager.getStreamMaxVolume(AudioManager.STREAM_RING) / 2
                            )
                            audioManager.setStreamVolume(AudioManager.STREAM_RING, savedRingVol, 0)
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.e("ActionEngine", "SecurityException setting ringer mode: ${e.message}")
            }
        }

        if (mediaMuteRule) {
            if (!runtimePrefs.getBoolean("did_mute_media", false)) {
                runtimePrefs.edit()
                    .putInt("saved_media_volume", audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
                    .putBoolean("did_mute_media", true)
                    .commit()
            }
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } else if (runtimePrefs.getBoolean("did_mute_media", false)) {
            val savedMediaVolume = runtimePrefs.getInt(
                "saved_media_volume",
                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2
            )
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, savedMediaVolume, 0)
            runtimePrefs.edit().putBoolean("did_mute_media", false).commit()
        }

        if (dndRule) {
            setSystemDndFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } else if (runtimePrefs.getBoolean("is_managing_audio", false)) {
            val savedFilter = runtimePrefs.getInt(
                "saved_interruption_filter",
                NotificationManager.INTERRUPTION_FILTER_ALL
            )
            setSystemDndFilter(savedFilter)
        }
    }

    private fun isServiceEnabled(): Boolean {
        return prefs.getBoolean("service_enabled", true)
    }

    private fun getActiveZones(): Set<String> {
        return HashSet(runtimePrefs.getStringSet("active_zone_ids", emptySet()) ?: emptySet())
    }

    private fun saveActiveZones(zones: Set<String>) {
        runtimePrefs.edit().putStringSet("active_zone_ids", HashSet(zones)).commit()
    }

    private fun saveCurrentState() {
        if (runtimePrefs.getBoolean("is_managing_audio", false)) return

        val currentRinger = audioManager.ringerMode
        val currentRingVolume = audioManager.getStreamVolume(AudioManager.STREAM_RING)
        val currentMediaVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val currentFilter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationManager.currentInterruptionFilter
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }

        runtimePrefs.edit()
            .putBoolean("is_managing_audio", true)
            .putInt("saved_ringer_mode", currentRinger)
            .putInt("saved_ring_volume", currentRingVolume)
            .putInt("saved_media_volume", currentMediaVolume)
            .putInt("saved_interruption_filter", currentFilter)
            .putBoolean("did_mute_media", false)
            .commit()
    }

    private fun restoreToDefaultRing() {
        if (!runtimePrefs.getBoolean("is_managing_audio", false)) return

        val savedRinger = runtimePrefs.getInt("saved_ringer_mode", AudioManager.RINGER_MODE_NORMAL)
        val savedRingVolume = runtimePrefs.getInt("saved_ring_volume", audioManager.getStreamMaxVolume(AudioManager.STREAM_RING) / 2)
        val savedMediaVolume = runtimePrefs.getInt("saved_media_volume", audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2)
        val savedFilter = runtimePrefs.getInt("saved_interruption_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
        val didMuteMedia = runtimePrefs.getBoolean("did_mute_media", false)

        try {
            setSystemDndFilter(savedFilter)
            val hasDndAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                notificationManager.isNotificationPolicyAccessGranted
            } else true

            if (hasDndAccess) {
                audioManager.ringerMode = savedRinger
            }
            // Only restore STREAM_RING volume when restoring NORMAL mode; setting >0 forces Android out of VIBRATE/SILENT
            if (savedRinger == AudioManager.RINGER_MODE_NORMAL && savedRingVolume > 0) {
                audioManager.setStreamVolume(AudioManager.STREAM_RING, savedRingVolume, 0)
            }
            if (didMuteMedia) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, savedMediaVolume, 0)
            }
        } catch (e: Exception) {
            Log.e("ActionEngine", "Error during restoration: ${e.message}")
        }

        runtimePrefs.edit()
            .putBoolean("is_managing_audio", false)
            .putBoolean("did_mute_media", false)
            .commit()
    }

    private fun setSystemDndFilter(filter: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(filter)
        }
    }

    private fun updateStatusNotification() {
        if (!isServiceEnabled()) {
            notificationManager.cancel(1001)
            return
        }
        if (!hasPostNotificationsPermission()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Sifer Status", NotificationManager.IMPORTANCE_LOW)
            notificationManager.createNotificationChannel(channel)
        }

        val activeZones = getActiveZones()
        val contentText = if (activeZones.isEmpty()) "Scanning for Havens..." else "Protected: Active in ${activeZones.size} Haven(s)"

        val intent = Intent(appContext, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(appContext, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle("Sifer Protection Active")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        notificationManager.notify(1001, notification)
    }
}
