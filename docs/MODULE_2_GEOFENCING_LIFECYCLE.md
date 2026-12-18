# Module 2 Audit: Geofencing & Lifecycle Triggers

**Files Covered:**
- `app/src/main/java/com/rohit/sifer/logic/GeofenceManager.kt`
- `app/src/main/java/com/rohit/sifer/logic/GeofenceBroadcastReceiver.kt`
- `app/src/main/java/com/rohit/sifer/logic/BootReceiver.kt`
- Related wiring: `app/src/main/AndroidManifest.xml` (lines 39–51), `app/src/main/java/com/rohit/sifer/ui/SiferViewModel.kt` (lines 236–331)

---

## 1. Current Implementation Summary
- **`GeofenceManager`**: Wraps Google Play Services `GeofencingClient` using a shared `PendingIntent.getBroadcast(...)` targeting `GeofenceBroadcastReceiver`. Registers geofences with `Geofence.NEVER_EXPIRE`, `GEOFENCE_TRANSITION_ENTER or GEOFENCE_TRANSITION_EXIT`, and `INITIAL_TRIGGER_ENTER`.
- **`GeofenceBroadcastReceiver`**: Receives `GeofencingEvent` broadcasts, checks `hasError()`, and loops over `triggeringGeofences` to call `ActionEngine.enterZone(requestId)` or `ActionEngine.exitZone(requestId)`.
- **`BootReceiver`**: Listens for `Intent.ACTION_BOOT_COMPLETED`, checks `service_enabled` and `auto_start_on_boot` in `sifer_prefs`, queries Room `zoneDao.getAllZones().first()` inside `CoroutineScope(Dispatchers.IO)` with `goAsync()`, and calls `GeofenceManager.addGeofences(zones)`.

---

## 2. Bugs & Root Causes (Why It Works Sometimes, Then Stops)

### B1. `GeofenceBroadcastReceiver` does not use `goAsync()` for async `ActionEngine` work
- **Where:** `GeofenceBroadcastReceiver.kt:11–44` → `ActionEngine.kt:61, 146`
- **Problem:** `onReceive()` calls `actionEngine.enterZone()` / `exitZone()` and returns immediately. Inside `ActionEngine.enterZone()`, database lookup (`zoneDao.getZoneById`), state saving, DND/audio changes, and notifications run inside an unawaited `CoroutineScope(Dispatchers.IO).launch`. Once `onReceive()` returns, Android can immediately freeze or kill the background process (Doze / App Standby) before the coroutine finishes.
- **Impact:** Intermittent missed silence/DND transitions, missing notifications, or partial state updates when the app is in the background.
- **Fix:** Use `val pendingResult = goAsync()` in `GeofenceBroadcastReceiver.onReceive()`, await all `enterZone`/`exitZone` operations in a coroutine (with a `SupervisorJob` + timeout safety), and call `pendingResult.finish()` in `finally`.

### B2. Geofences are silently wiped on App Update (and never re-registered on App Launch)
- **Where:** `AndroidManifest.xml:44–51`, `BootReceiver.kt:14`, `MainActivity.kt` / `SiferViewModel.kt:78–80`
- **Problem:** Android clears all registered `GeofencingClient` geofences whenever an app is updated (including via Sifer's own `UpdateManager`). `BootReceiver` only listens to `ACTION_BOOT_COMPLETED`, not `ACTION_MY_PACKAGE_REPLACED`. Additionally, `SiferViewModel.init` / `MainActivity.onCreate` never re-syncs geofences with Play Services when the app opens.
- **Impact:** After any app update (or Play Services reset), geofencing silently stops working until the user manually toggles the master switch off and on or reboots the phone.
- **Fix:**
  1. Register `ACTION_MY_PACKAGE_REPLACED` (and OEM quick-boot actions like `android.intent.action.QUICKBOOT_POWERON`) in `AndroidManifest.xml` and handle them in `BootReceiver` (or a dedicated receiver).
  2. Re-register enabled geofences on app startup when `service_enabled == true` and location permissions are granted.

### B3. `BootReceiver` calls `pendingResult.finish()` before `addGeofences()` Task completes
- **Where:** `BootReceiver.kt:25–34`
- **Problem:** `geofenceManager.addGeofences(zones)` is fire-and-forget (Play Services IPC `Task` runs asynchronously). `CoroutineScope(Dispatchers.IO).launch` immediately reaches `finally { pendingResult.finish() }` right after calling `addGeofences(zones)`, before Play Services confirms registration.
- **Impact:** On slow boots, the process can be killed before the geofence IPC completes.
- **Fix:** Await the `addGeofences` `Task` (e.g., via `awaitResult()` or `suspendCancellableCoroutine`) inside `BootReceiver` before calling `pendingResult.finish()`.

### B4. `GeofenceBroadcastReceiver` is `android:exported="true"` with no permission guard
- **Where:** `AndroidManifest.xml:39–42`
- **Problem:** Any external app on the device can send a forged `Intent` to `GeofenceBroadcastReceiver` to trigger `enterZone` / `exitZone` (silencing or unsilencing the user's phone).
- **Fix:** Set `android:exported="false"` (Play Services delivers `PendingIntent`s created by the app's own UID without needing `exported="true"`).

### B5. `GeofenceBroadcastReceiver` ignores `GEOFENCE_NOT_AVAILABLE` and other error codes
- **Where:** `GeofenceBroadcastReceiver.kt:18–21`
- **Problem:** When `geofencingEvent.hasError()` is true (for example `GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE` = `1000` when the user toggles Location Off, or `1004` when background location is revoked), the receiver only logs and returns. It neither recovers when location returns nor reconciles `active_zone_ids`.
- **Impact:** If Location is turned off while inside a Haven, `active_zone_ids` remains stuck and the phone stays silenced even after leaving; when Location is turned back on, geofences may remain dropped.
- **Fix:** Handle specific `GeofenceStatusCodes` (especially `GEOFENCE_NOT_AVAILABLE` and `GEOFENCE_INSUFFICIENT_LOCATION_PERMISSION`), notify/prompt the user if permissions/location are lost, and listen for `LocationManager.PROVIDERS_CHANGED_ACTION` / `MODE_CHANGED_ACTION` (or periodic `WorkManager` sync) to re-register geofences when Location is re-enabled.

### B6. Silent registration failures (`onFailure` callbacks ignored everywhere)
- **Where:** `GeofenceManager.kt:28, 55, 83, 95`; callers in `BootReceiver.kt:28` and `SiferViewModel.kt:243, 247, 291, 300, 320, 324`
- **Problem:** Every caller invokes `GeofenceManager` without passing `onFailure`. If Play Services fails (missing background permission, Location off in system settings, `GEOFENCE_TOO_MANY_GEOFENCES`, Play Services unavailable), it fails silently.
- **Fix:** Propagate errors (return `Result` / `suspend` functions instead of fire-and-forget callbacks) so `SiferViewModel` can surface errors to the user and `BootReceiver`/workers can schedule retries.

---

## 3. Edge Cases & Architectural Gaps

### E1. No `GEOFENCE_TRANSITION_DWELL` or `setNotificationResponsiveness` (GPS Jitter / Flapping)
- **Where:** `GeofenceManager.kt:31–36, 57–62`
- **Details:** Only `ENTER` and `EXIT` are registered, with no `setNotificationResponsiveness` and no dwell delay. Near the edge of a Haven (especially indoors with Wi-Fi/cell drift), GPS jitter can rapidly fire `ENTER` → `EXIT` → `ENTER`, causing repeated notifications and audio mode flips.
- **Improvement:** Consider adding `setNotificationResponsiveness(15_000)` (or configurable responsiveness) to balance battery vs latency, and optionally `GEOFENCE_TRANSITION_DWELL` (`setLoiteringDelay`) or a short debounce/hysteresis in `ActionEngine` on exit.

### E2. Small Radius Reliability (< 100m)
- **Where:** `GeofenceManager.kt:33, 59` (and `UpdateManager.RemoteConfig.minRadius = 50f`)
- **Details:** Android's `GeofencingClient` relies heavily on Wi-Fi/cell triangulation in the background to save battery; radii below 100m–150m frequently miss `ENTER` or delay `EXIT` significantly when the screen is off.
- **Improvement:** Warn users in UI when setting radius < 100m, or combine geofencing with a periodic/fallback proximity check (`WorkManager`) when needed.

### E3. Race Condition Between `addGeofence(s)` (`INITIAL_TRIGGER_ENTER`) and `refreshCurrentState()`
- **Where:** `SiferViewModel.kt:243–245, 291–293, 320–322`
- **Details:** `addGeofence` uses `INITIAL_TRIGGER_ENTER`, which asynchronously triggers `GeofenceBroadcastReceiver`. Simultaneously, `SiferViewModel` immediately calls `actionEngine.refreshCurrentState()`, which also checks proximity and calls `showEntryNotification()`. Both paths can race on `active_zone_ids` and duplicate entry alerts.
- **Improvement:** Make `GeofenceManager` `suspend` and coordinate state updates through a single serialized path in `ActionEngine`.

### E4. Missing Runtime Permission Guard Before Calling `GeofencingClient`
- **Where:** `GeofenceManager.kt:27, 54` (`@SuppressLint("MissingPermission")`)
- **Details:** Neither `GeofenceManager` nor `BootReceiver` verifies `ACCESS_FINE_LOCATION` and `ACCESS_BACKGROUND_LOCATION` (Android 10+ / API 29+) before calling `geofencingClient.addGeofences(...)`. If Android auto-revokes permissions or the user downgrades to "While using app", calls fail or throw `SecurityException`.
- **Improvement:** Add a `hasRequiredLocationPermissions()` check inside `GeofenceManager` and return a clear failure state when missing.

### E5. Play Services 100-Geofence Hard Limit
- **Where:** `GeofenceManager.kt:55–81`
- **Details:** Play Services allows at most 100 geofences per app (`GEOFENCE_TOO_MANY_GEOFENCES`). There is no guard or warning if a user enables >100 zones.
- **Improvement:** Enforce/warn at 100 enabled zones or sort by nearest/most recent.

### E6. `GeofenceManager` Context Retention
- **Where:** `GeofenceManager.kt:13`
- **Details:** `GeofenceManager(private val context: Context)` stores whatever `Context` is passed. If ever instantiated with an `Activity` context, it could leak.
- **Improvement:** Store `private val appContext = context.applicationContext`.

### E7. Boot State Reconciliation
- **Where:** `BootReceiver.kt:27–28`
- **Details:** On boot, `BootReceiver` re-registers geofences, but does not call `actionEngine.refreshCurrentState()`. If the device had stale `active_zone_ids` persisted in `SharedPreferences` before shutting down (e.g., user rebooted after leaving a zone without an `EXIT` event), or is already inside a zone at boot without a quick GPS lock, state can be out of sync.
- **Improvement:** Call `actionEngine.refreshCurrentState()` after `addGeofences(zones)` completes in `BootReceiver`.

---

## 4. Recommended Action Plan for Module 2
1. **Immediate (High Impact):**
   - Add `goAsync()` + coroutine completion to `GeofenceBroadcastReceiver`.
   - Fix `BootReceiver` to await `addGeofences` before `pendingResult.finish()`, and also trigger `refreshCurrentState()`.
   - Add `ACTION_MY_PACKAGE_REPLACED` (and quickboot actions) to `BootReceiver` + re-sync geofences on app launch.
   - Change `GeofenceBroadcastReceiver` `android:exported` to `"false"`.
2. **Reliability & Error Handling:**
   - Convert `GeofenceManager` methods to `suspend` returning `Result<Unit>` with explicit permission checks and `applicationContext`.
   - Handle `GEOFENCE_NOT_AVAILABLE` / `GEOFENCE_INSUFFICIENT_LOCATION_PERMISSION` in `GeofenceBroadcastReceiver` and re-sync on Location provider changes.
   - Tune `setNotificationResponsiveness` and add optional `DWELL` / exit hysteresis.
