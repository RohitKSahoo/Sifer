package com.rohit.sifer.logic

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import com.rohit.sifer.MainActivity
import com.rohit.sifer.R
import com.rohit.sifer.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SiferTileService : TileService() {

    companion object {
        private const val TAG = "SiferTileService"

        internal data class TileDisplayState(val state: Int, val subtitle: String)

        internal fun computeTileState(
            hasPermissions: Boolean,
            isEnabled: Boolean,
            activeZoneCount: Int
        ): TileDisplayState {
            return when {
                !hasPermissions -> TileDisplayState(Tile.STATE_UNAVAILABLE, "Setup needed")
                isEnabled -> TileDisplayState(
                    Tile.STATE_ACTIVE,
                    if (activeZoneCount > 0) "Active ($activeZoneCount)" else "Scanning"
                )
                else -> TileDisplayState(Tile.STATE_INACTIVE, "Paused")
            }
        }

        fun requestTileSync(context: Context) {
            val appCtx = context.applicationContext
            try {
                requestListeningState(appCtx, ComponentName(appCtx, SiferTileService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "requestListeningState failed: ${e.message}")
            }
        }

        fun promptAddTile(context: Context, onResult: (Int) -> Unit = {}) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val appCtx = context.applicationContext
            val statusBarManager = appCtx.getSystemService(Context.STATUS_BAR_SERVICE) as? StatusBarManager ?: return
            statusBarManager.requestAddTileService(
                ComponentName(appCtx, SiferTileService::class.java),
                appCtx.getString(R.string.qs_tile_label),
                Icon.createWithResource(appCtx, R.drawable.ic_qs_tile),
                ContextCompat.getMainExecutor(appCtx)
            ) { resultCode ->
                onResult(resultCode)
            }
        }
    }

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val appCtx = applicationContext
        val geofenceManager = GeofenceManager(appCtx)

        if (!geofenceManager.hasRequiredPermissions()) {
            openAppWithCollapse()
            return
        }

        toggleServiceState()
    }

    private fun toggleServiceState() {
        val appCtx = applicationContext
        val prefs = appCtx.getSharedPreferences("sifer_prefs", Context.MODE_PRIVATE)
        val newEnabled = !prefs.getBoolean("service_enabled", true)
        prefs.edit().putBoolean("service_enabled", newEnabled).commit()

        val geofenceManager = GeofenceManager(appCtx)
        val actionEngine = ActionEngine(appCtx)

        if (newEnabled) {
            // Start ForegroundService immediately within onClick() exemption window
            SiferMonitorService.start(appCtx)
            tileScope.launch {
                val zones = AppDatabase.getDatabase(appCtx).zoneDao().getEnabledZonesOnce()
                geofenceManager.addGeofences(zones)
                actionEngine.refreshCurrentStateSync()
                syncTile()
            }
        } else {
            SiferMonitorService.stop(appCtx)
            actionEngine.stopServiceManually()
            tileScope.launch {
                geofenceManager.removeAllGeofences()
            }
        }

        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val appCtx = applicationContext
        val prefs = appCtx.getSharedPreferences("sifer_prefs", Context.MODE_PRIVATE)
        val runtimePrefs = appCtx.getSharedPreferences("sifer_runtime_prefs", Context.MODE_PRIVATE)

        val hasPermissions = GeofenceManager(appCtx).hasRequiredPermissions()
        val isEnabled = prefs.getBoolean("service_enabled", true)
        val activeZones = runtimePrefs.getStringSet("active_zone_ids", emptySet()) ?: emptySet()

        tile.label = getString(R.string.qs_tile_label)
        tile.icon = Icon.createWithResource(appCtx, R.drawable.ic_qs_tile)

        val displayState = computeTileState(hasPermissions, isEnabled, activeZones.size)
        tile.state = displayState.state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = displayState.subtitle
        }

        tile.updateTile()
    }

    private fun openAppWithCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
