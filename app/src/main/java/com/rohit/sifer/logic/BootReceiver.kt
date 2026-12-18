package com.rohit.sifer.logic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.rohit.sifer.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences("sifer_prefs", Context.MODE_PRIVATE)
        val isServiceEnabled = prefs.getBoolean("service_enabled", true)
        val isAutoStartEnabled = prefs.getBoolean("auto_start_on_boot", true)

        val shouldRestore = isServiceEnabled &&
            (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED || isAutoStartEnabled)

        if (!shouldRestore) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val geofenceManager = GeofenceManager(appContext)
                val zoneDao = AppDatabase.getDatabase(appContext).zoneDao()
                val zones = zoneDao.getEnabledZonesOnce()
                geofenceManager.addGeofences(zones)
                    .onFailure { e -> Log.e(TAG, "Geofence sync failed on ${intent.action}: ${e.message}") }
                if (geofenceManager.hasRequiredPermissions()) {
                    SiferMonitorService.start(appContext)
                }
                ActionEngine(appContext).refreshCurrentState()
                SiferTileService.requestTileSync(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register geofences on ${intent.action}: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
