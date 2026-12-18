# Module 5 Audit: UI Screens & Map / Zone Management

**Files Covered:**
- `app/src/main/java/com/rohit/sifer/ui/HomeScreen.kt`
- `app/src/main/java/com/rohit/sifer/ui/AddHavenScreen.kt`
- `app/src/main/java/com/rohit/sifer/ui/SettingsScreen.kt`
- `app/src/main/java/com/rohit/sifer/ui/ExcludedAppsScreen.kt`
- `app/src/main/java/com/rohit/sifer/ui/SiferComponents.kt` & `ui/theme/*`

---

## 1. Current Implementation Summary
- **`HomeScreen`**: Master protection card (`PAUSE` / `RESUME`), 3 global rule tiles (`DND`, `Vibrate`, `Media`), and `LazyColumn` of saved Havens with enable switch and delete button.
- **`AddHavenScreen`**: Fullscreen OSMdroid `MapView`, Photon (`photon.komoot.io`) location search with 250ms debounce, zoom/my-location controls, Haven name input, radius slider (`50m–500m`), and `ESTABLISH HAVEN` button.
- **`SettingsScreen`**: Displays permission/system status (`Precise Location`, `Background Location`, `DND Access`, `Notification Access`, `Battery Optimization`), `Auto-Start on Boot` toggle, navigation to `ExcludedAppsScreen`, manual update check, and GitHub link.
- **`ExcludedAppsScreen`**: Loads launchable installed apps, provides search filtering, and toggles `excluded_apps` in `SiferViewModel`.

---

## 2. Bugs & Flaws

### B1. `AddHavenScreen` does not reset form state after adding a Haven
- **Where:** `AddHavenScreen.kt:121–124, 450–461`
- **Problem:** After tapping `ESTABLISH HAVEN` and navigating back to `HomeScreen`, `zoneName`, `searchQuery`, `radius`, and `suggestions` are never cleared (and `HorizontalPager` keeps page 1 alive via `beyondViewportPageCount = 2`). Re-opening `AddHavenScreen` shows the previous Haven's name and search text. Also `zoneName` is saved untrimmed, and tapping `ESTABLISH HAVEN` with a blank name fails silently with no feedback.
- **Fix:** Trim `zoneName`, show a validation toast/inline error when blank, and reset `zoneName = ""`, `searchQuery = ""`, `suggestions = emptyList()`, `radius = 100f` after `viewModel.addZone(...)`.

### B2. `AddHavenScreen` Photon HTTP connection lacks `readTimeout`, `disconnect()`, and error cleanup
- **Where:** `AddHavenScreen.kt:175–219`
- **Problem:** `HttpURLConnection` sets `connectTimeout = 5000` but no `readTimeout`, never calls `connection.disconnect()` in a `finally` block, and swallows exceptions without clearing stale `suggestions` or informing the user when offline/rate-limited.
- **Fix:** Set `readTimeout = 5000`, wrap in `try { ... } finally { connection.disconnect() }`, and handle non-200 responses cleanly.

### B3. `ExcludedAppsScreen` converts `Drawable` to `Bitmap` on every recomposition
- **Where:** `ExcludedAppsScreen.kt:61, 163–168`
- **Problem:** `icon.toBitmap().asImageBitmap()` runs directly inside `LazyColumn` item composition, allocating new bitmaps on scroll/search/toggle. Also, Sifer itself (`context.packageName`) is not excluded from the list, and there is no warning banner when **Notification Access** is OFF (meaning exclusions won't actually work).
- **Fix:** Pre-convert/cache `ImageBitmap` (bounded size e.g. 64×64) on `Dispatchers.IO` or `remember(app.packageName)`, exclude `context.packageName`, and show a banner linking to Notification Access settings when `hasNotificationAccess == false`.

### B4. Accidental single-tap deletion on `HomeScreen`
- **Where:** `HomeScreen.kt:227–229`
- **Problem:** Tapping the delete trash icon on `HomeZoneItem` immediately deletes the Haven and removes its geofence with no confirmation dialog or undo.
- **Fix:** Add a confirmation `AlertDialog` (or undo snackbar) before calling `viewModel.deleteZone(zone)`.

---

## 3. Edge Cases & UX Improvements

### E1. No live radius preview circle on `AddHavenScreen`
- **Where:** `AddHavenScreen.kt:94–119, 262–272, 436–446`
- **Details:** Existing Havens render green circles, and the center has a `+` crosshair, but dragging the `RADIUS` slider (`50m–500m`) does not draw a live preview circle around the map center. Users cannot visually judge how large the geofence is before saving.
- **Improvement:** Add a `Polygon` preview circle centered on `mapView.mapCenter` that updates as the map pans or `radius` changes (using `MapListener` + `LaunchedEffect(radius)`), plus a warning badge when `radius < 100f` noting GPS/cell geofence accuracy limits.

### E2. No Haven editing or "Currently Active" indicator on `HomeScreen`
- **Where:** `HomeScreen.kt:193–237`
- **Details:** Users cannot edit an existing Haven's name or radius without deleting and recreating it, and `HomeZoneItem` does not show whether the user is currently *inside* that Haven (`active_zone_ids`).
- **Improvement:** Expose `activeZoneIds` from `ActionEngine` / `SiferPreferences` to show an `"INSIDE"` badge on active Havens, and add an edit modal/flow.

### E3. Unused `RemoteConfig` bounds & dead code in `AddHavenScreen`
- **Where:** `AddHavenScreen.kt:4, 6, 68, 439`
- **Details:** `Geocoder`, `android.view.View`, and `scope = rememberCoroutineScope()` are unused. Also, the slider range `50f..500f` is hardcoded instead of using `RemoteConfig` bounds if intended.

### E4. `SettingsScreen` copy & OEM Autostart clarity
- **Where:** `SettingsScreen.kt:74, 88, 150, 240`
- **Details:** `AUTO-START ON BOOT` only controls Sifer's `BootReceiver` preference—on Xiaomi/Oppo/Vivo/OnePlus devices, users also need OEM "Autostart" / "Unrestricted Battery" permissions, which can be clarified in the description.

---

## 4. Recommended Action Plan for Module 5
1. Reset `AddHavenScreen` state on submit, add blank-name validation feedback, and add a live radius preview circle on the map.
2. Fix `HttpURLConnection` `readTimeout` + `disconnect()` in Photon search.
3. Add delete confirmation dialog in `HomeScreen` and show active-zone status.
4. Cache app icons as `ImageBitmap` in `ExcludedAppsScreen`, filter out Sifer itself, and warn if Notification Access is disabled.
