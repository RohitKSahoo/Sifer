package com.rohit.sifer.logic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GeofenceBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "GeofenceReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val geofencingEvent = GeofencingEvent.fromIntent(intent)
        if (geofencingEvent == null) {
            Log.e(TAG, "GeofencingEvent is null")
            return
        }

        if (geofencingEvent.hasError()) {
            val errorCode = geofencingEvent.errorCode
            val errorMsg = GeofenceStatusCodes.getStatusCodeString(errorCode)
            Log.e(TAG, "GeofencingEvent error ($errorCode): $errorMsg")
            if (errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE ||
                errorCode == GeofenceStatusCodes.GEOFENCE_INSUFFICIENT_LOCATION_PERMISSION
            ) {
                // Reconcile state so the device does not stay stuck silenced if location/permission was revoked
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        ActionEngine(appContext).refreshCurrentState()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error reconciling state on geofence error: ${e.message}", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        val transition = geofencingEvent.geofenceTransition
        val triggeringGeofences = geofencingEvent.triggeringGeofences ?: emptyList()
        if (triggeringGeofences.isEmpty()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val actionEngine = ActionEngine(appContext)
                when (transition) {
                    Geofence.GEOFENCE_TRANSITION_ENTER, Geofence.GEOFENCE_TRANSITION_DWELL -> {
                        triggeringGeofences.forEach { geofence ->
                            Log.d(TAG, "Geofence ENTER ($transition): ${geofence.requestId}")
                            actionEngine.enterZone(geofence.requestId)
                        }
                    }
                    Geofence.GEOFENCE_TRANSITION_EXIT -> {
                        triggeringGeofences.forEach { geofence ->
                            Log.d(TAG, "Geofence EXIT: ${geofence.requestId}")
                            actionEngine.exitZone(geofence.requestId)
                        }
                    }
                    else -> {
                        Log.e(TAG, "Unknown geofence transition: $transition")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process geofence transition: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
