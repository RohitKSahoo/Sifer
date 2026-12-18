# Module 4 Audit: App Shell, Permissions & Onboarding

**Files Covered:**
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/rohit/sifer/MainActivity.kt`
- `app/src/main/java/com/rohit/sifer/ui/OnboardingPermissionsScreen.kt`
- `app/src/main/java/com/rohit/sifer/ui/SiferViewModel.kt`

---

## 1. Current Implementation Summary
- **`AndroidManifest.xml`**: Declares 12 permissions (Location + Background Location, DND Policy, Audio Settings, Ignore Battery Optimizations, Boot Completed, Post Notifications, Request Install Packages, Query All Packages), `MainActivity`, `GeofenceBroadcastReceiver`, `BootReceiver`, `FileProvider`, and `SiferNotificationListener`.
- **`MainActivity.kt`**: Configures OSMdroid tile cache (`600MB`), schedules daily `UpdateWorker` via `WorkManager`, gates UI behind `OnboardingPermissionsScreen` until core permissions are granted, hosts a 3-page `HorizontalPager` (`HomeScreen`, `AddHavenScreen`, `SettingsScreen`/`ExcludedAppsScreen`), and renders the update dialog.
- **`OnboardingPermissionsScreen.kt`**: Checklist for Precise Location, Background Location, Post Notifications, DND Access, and optional Notification Access.
- **`SiferViewModel.kt`**: Holds permission states, global rule toggles, `excludedApps`, `allZones` Flow, `toggleMutex` for zone toggling, and update download/install orchestration.

---

## 2. Bugs & Root Causes

### B1. Stale state read in `MainActivity` `ON_RESUME` observer
- **Where:** `MainActivity.kt:143–159`
- **Problem:** `DisposableEffect(lifecycleOwner)` captures the local `val hasLocation`, `hasBgLocation`, `hasDnd`, `hasPostNotif` values from the initial composition. Inside `ON_RESUME`, `viewModel.refreshPermissionStates()` mutates `viewModel`'s `MutableState`s, and the next line evaluates `hasLocation && hasBgLocation && ...` using the **stale** captured values before recomposition.
- **Impact:** Returning from System Settings (after granting DND or Background Location) can fail to update `isOnboardingComplete` until another lifecycle event or tap occurs.
- **Fix:** Read `viewModel.hasLocationPermission.value && viewModel.hasBackgroundLocationPermission.value && viewModel.hasDndPermission.value && viewModel.hasPostNotificationsPermission.value` directly, or derive onboarding state reactively from those `State`s.

### B2. Onboarding completion does not sync geofences or `ActionEngine`
- **Where:** `MainActivity.kt:175–182`, `SiferViewModel.kt:78–86`
- **Problem:** `SiferViewModel.init` calls `actionEngine.refreshCurrentState()` immediately at app launch—*before* the user has granted permissions in `OnboardingPermissionsScreen`. When `onOnboardingComplete` fires, neither `geofenceManager.addGeofences(...)` nor `actionEngine.refreshCurrentState()` is called.
- **Fix:** Trigger `geofenceManager.addGeofences(...)` and `actionEngine.refreshCurrentState()` inside `onOnboardingComplete` (and on app startup when permissions are already granted and `isServiceEnabled` is true).

### B3. Permanently denied Location permission traps the user on Onboarding
- **Where:** `OnboardingPermissionsScreen.kt:150–159, 196–202`
- **Problem:** If the user denies `ACCESS_FINE_LOCATION` (or `POST_NOTIFICATIONS` on Android 13+) twice, Android suppresses the system permission dialog. Tapping the item keeps launching the system prompt, which silently returns `false` without redirecting to App Settings. Also, if the user grants **Approximate** location only (`ACCESS_COARSE_LOCATION` without `ACCESS_FINE_LOCATION`), `checkLocationPermission()` stays `false` with no explanation.
- **Fix:** Detect permanent denial (`!ActivityCompat.shouldShowRequestPermissionRationale(...)` after a denied attempt) or Approximate-only grant, and redirect to `viewModel.openLocationSettings()` with a clear message to enable **Precise** location.

### B4. System Back button exits the app from `ExcludedAppsScreen`
- **Where:** `MainActivity.kt:401–408`
- **Problem:** `activeSubScreen` (`"excluded_apps"`) is managed as local state without a `BackHandler`. Pressing the hardware/gesture Back button while in `ExcludedAppsScreen` closes the entire app instead of navigating back to `SettingsScreen`.
- **Fix:** Add `BackHandler(enabled = activeSubScreen != null) { activeSubScreen = null }` in `MainActivity.kt`.

### B5. `android:usesCleartextTraffic="true"` enabled globally
- **Where:** `AndroidManifest.xml:27`
- **Problem:** Allows unencrypted HTTP traffic app-wide. GitHub API, `raw.githubusercontent.com`, and OpenStreetMap tile servers all support HTTPS.
- **Fix:** Remove `android:usesCleartextTraffic="true"` (and ensure any map tile/geocoding URLs use `https://`).

### B6. Redundant `.height()` modifier in `OnboardingPermissionsScreen`
- **Where:** `OnboardingPermissionsScreen.kt:116–120`
- **Problem:** `.height(10.dp).width(80.dp).height(3.dp)` applies `.height(10.dp)` first, making `.height(3.dp)` ineffective.
- **Fix:** Keep only `.height(3.dp)` (or the intended thickness).

---

## 3. Edge Cases & Improvements

### E1. Battery Optimization not surfaced during Onboarding
- **Where:** `OnboardingPermissionsScreen.kt`, `SettingsScreen.kt`
- **Details:** `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` is only shown in `SettingsScreen`. On Samsung, Xiaomi, OnePlus, Oppo, and Vivo devices, leaving battery optimization enabled is one of the primary reasons background geofencing stops working after a few hours/days.
- **Improvement:** Add a "Recommended" Battery Optimization item to `OnboardingPermissionsScreen` (with a note for OEM autostart/battery settings where applicable).

### E2. Permission revocation after onboarding
- **Where:** `MainActivity.kt:158–159`, `SiferViewModel.kt:236–331`
- **Details:** If a user revokes Location or DND permission in Android Settings after onboarding, `MainActivity` returns to `OnboardingPermissionsScreen` on resume (good), **but** `SiferViewModel` actions (`toggleService`, `addZone`, `toggleZone`) do not guard against missing permissions if triggered before a resume check.
- **Improvement:** Validate required permissions in `SiferViewModel` before calling `GeofenceManager` or `ActionEngine`.

### E3. `QUERY_ALL_PACKAGES` Play Store policy risk
- **Where:** `AndroidManifest.xml:16`
- **Details:** Fine for direct APK/GitHub distribution, but if ever published to Google Play, `QUERY_ALL_PACKAGES` requires special declaration. Using a `<queries>` block with `ACTION_MAIN` + `CATEGORY_LAUNCHER` covers `ExcludedAppsScreen` without broad package visibility.

---

## 4. Recommended Action Plan for Module 4
1. Fix the `ON_RESUME` stale snapshot read in `MainActivity.kt` and trigger geofence + `ActionEngine` sync on `onOnboardingComplete` and app launch.
2. Add `BackHandler` for `ExcludedAppsScreen` in `MainActivity.kt`.
3. Handle permanent permission denial and Approximate-vs-Precise location in `OnboardingPermissionsScreen.kt`.
4. Remove `android:usesCleartextTraffic="true"` from `AndroidManifest.xml`.
5. Surface Battery Optimization as a recommended step in `OnboardingPermissionsScreen`.
