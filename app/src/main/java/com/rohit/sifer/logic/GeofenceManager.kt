package com.rohit.sifer.logic

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Task
import com.rohit.sifer.data.Zone
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class GeofenceManager(context: Context) {

    private val appContext = context.applicationContext
    private val geofencingClient = LocationServices.getGeofencingClient(appContext)

    companion object {
        private const val TAG = "GeofenceManager"
        private const val MAX_GEOFENCES = 100
        private const val RESPONSIVENESS_MS = 15_000
    }

    private val geofencePendingIntent: PendingIntent by lazy {
        val intent = Intent(appContext, GeofenceBroadcastReceiver::class.java)
        PendingIntent.getBroadcast(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }

    fun hasRequiredPermissions(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val bgGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return fineGranted && bgGranted
    }

    private fun buildGeofence(zone: Zone): Geofence {
        return Geofence.Builder()
            .setRequestId(zone.id.toString())
            .setCircularRegion(zone.latitude, zone.longitude, zone.radius)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setNotificationResponsiveness(RESPONSIVENESS_MS)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
    }

    @SuppressLint("MissingPermission")
    suspend fun addGeofence(zone: Zone): Result<Unit> {
        if (!zone.isEnabled) return Result.success(Unit)
        if (!hasRequiredPermissions()) {
            return Result.failure(SecurityException("Missing fine or background location permission"))
        }

        val geofencingRequest = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(buildGeofence(zone))
            .build()

        return geofencingClient.addGeofences(geofencingRequest, geofencePendingIntent)
            .awaitUnit("Geofence added: ${zone.name}", "Failed to add geofence ${zone.name}")
    }

    @SuppressLint("MissingPermission")
    suspend fun addGeofences(zones: List<Zone>): Result<Unit> {
        val enabledZones = zones.filter { it.isEnabled }
        if (enabledZones.isEmpty()) return Result.success(Unit)
        if (!hasRequiredPermissions()) {
            return Result.failure(SecurityException("Missing fine or background location permission"))
        }

        if (enabledZones.size > MAX_GEOFENCES) {
            Log.w(TAG, "Enabled zones (${enabledZones.size}) exceed Play Services limit ($MAX_GEOFENCES); registering first $MAX_GEOFENCES")
        }

        val geofenceList = enabledZones.take(MAX_GEOFENCES).map(::buildGeofence)
        val geofencingRequest = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(geofenceList)
            .build()

        return geofencingClient.addGeofences(geofencingRequest, geofencePendingIntent)
            .awaitUnit("${geofenceList.size} geofences added", "Failed to add geofences")
    }

    suspend fun removeGeofence(zone: Zone): Result<Unit> {
        return geofencingClient.removeGeofences(listOf(zone.id.toString()))
            .awaitUnit("Geofence removed: ${zone.id}", "Failed to remove geofence ${zone.id}")
    }

    suspend fun removeAllGeofences(): Result<Unit> {
        return geofencingClient.removeGeofences(geofencePendingIntent)
            .awaitUnit("All geofences removed from system", "Failed to remove all geofences")
    }

    private suspend fun Task<Void>.awaitUnit(successMsg: String, failurePrefix: String): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener {
                Log.d(TAG, successMsg)
                if (cont.isActive) cont.resume(Result.success(Unit))
            }
            addOnFailureListener { e ->
                Log.e(TAG, "$failurePrefix: ${e.message}", e)
                if (cont.isActive) cont.resume(Result.failure(e))
            }
        }
}
