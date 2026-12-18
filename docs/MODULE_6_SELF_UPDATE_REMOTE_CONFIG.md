# Module 6 Audit: Self-Update & Remote Config

**Files Covered:**
- `app/src/main/java/com/rohit/sifer/logic/UpdateManager.kt`
- `app/src/main/java/com/rohit/sifer/logic/UpdateWorker.kt`
- `app/src/main/res/xml/file_paths.xml`

---

## 1. Current Implementation Summary
- **`UpdateManager`**:
  - `checkForUpdates()`: Queries GitHub Releases API (`RohitKSahoo/Sifer/releases/latest`), compares `tag_name` against `BuildConfig.VERSION_NAME`, and finds the first `.apk` asset URL.
  - `downloadApkWithProgress()`: Downloads the APK to `getExternalFilesDir(DIRECTORY_DOWNLOADS)/Sifer_Update.apk` with manual redirect handling and progress callbacks.
  - `installApk()`: Launches `ACTION_VIEW` with `FileProvider` URI and `FLAG_GRANT_READ_URI_PERMISSION`.
  - `fetchRemoteConfig()`: Fetches `remote_config.json` from GitHub `main` branch (currently unused).
- **`UpdateWorker`**: Daily `WorkManager` `CoroutineWorker` (network-constrained) that calls `checkForUpdates()` and posts a high-priority notification launching `MainActivity` with `trigger_update_check = true`.

---

## 2. Bugs & Flaws

### B1. `onProgress` and error callbacks invoked on `Dispatchers.IO`
- **Where:** `UpdateManager.kt:155, 167, 188` → `SiferViewModel.kt:117–128`
- **Problem:** `onProgress(...)` is called inside the `Dispatchers.IO` read loop on every 8KB chunk, mutating Compose `downloadProgress.value` from a background thread at high frequency. `onError("Too many redirects")` and `onError("Server returned code $status")` also run on `Dispatchers.IO` instead of `Dispatchers.Main`.
- **Fix:** Throttle progress updates (e.g., only emit when percentage changes by >= 1–2%) and dispatch `onProgress` / `onError` on `Dispatchers.Main` (or expose a `Flow<DownloadState>`).

### B2. Missing timeouts, `disconnect()`, and stream cleanup in `HttpURLConnection`
- **Where:** `UpdateManager.kt:42–55, 60–91, 144–196`
- **Problem:**
  1. `fetchRemoteConfig()`, `checkForUpdates()`, and `downloadApkWithProgress()` never set `connectTimeout` or `readTimeout`, and never call `connection.disconnect()` (including on each hop in the redirect loop).
  2. File streams (`input`, `output`) are not wrapped in `.use { ... }`; an exception mid-download leaks streams and leaves a partial/corrupt `Sifer_Update.apk`.
  3. Redirect `Location` header is not null-checked (`URL(newUrl)` throws if missing).
- **Fix:** Set `connectTimeout = 10_000` / `readTimeout = 15_000`, disconnect every `HttpURLConnection` in `finally`, use `.use` for streams, download to a `.tmp` file and rename on completion, and validate `Location != null`.

### B3. `hasUpdate = true` even when no `.apk` asset exists in the release
- **Where:** `UpdateManager.kt:73–88`, `MainActivity.kt:186`, `SiferViewModel.kt:108`
- **Problem:** If a GitHub release is created before the `.apk` is uploaded (or has no `.apk` asset), `downloadUrl` is `null` while `hasUpdate` is `true`. `MainActivity` shows the update dialog, and tapping `UPDATE` (`updateInfo.value?.downloadUrl ?: return`) silently does nothing.
- **Fix:** Only set `hasUpdate = hasNewerTag && downloadUrl != null` (or show `"Download not available yet"` in the dialog).

### B4. Version parsing edge cases in `isNewerVersion()`
- **Where:** `UpdateManager.kt:68, 94–109`
- **Problem:** `tag_name.replace("v", "")` strips *all* `'v'` characters (breaking tags like `v4.2.1-dev`), and any suffix like `-beta1` causes `.toInt()` to throw and fall back to `latest != current`, which flags older pre-release tags as newer.
- **Fix:** Use `.removePrefix("v").removePrefix("V").substringBefore("-")` before numeric comparison.

### B5. Unused `fetchRemoteConfig()` and dead imports
- **Where:** `UpdateManager.kt:3–4, 7, 40–56`
- **Problem:** `DownloadManager`, `BroadcastReceiver`, and `IntentFilter` imports are unused, and `fetchRemoteConfig()` is never called anywhere.
- **Fix:** Remove dead imports and either wire `fetchRemoteConfig()` (e.g., for `minRadius`/`maxRadius`/`maintenanceMode`) or remove it.

---

## 3. Edge Cases & Improvements

### E1. `getExternalFilesDir` nullability & APK cleanup
- **Where:** `UpdateManager.kt:173–178`
- **Details:** `getExternalFilesDir` can return `null` on rare devices with unmounted external storage, and `Sifer_Update.apk` remains on disk after installation.
- **Improvement:** Fallback to `context.filesDir` (and add `<files-path name="internal_files" path="." />` to `file_paths.xml`), and clean up old APKs on startup when `BuildConfig.VERSION_NAME` matches/exceeds the downloaded version.

### E2. Update snooze / dismissal persistence
- **Where:** `UpdateWorker.kt:24–26`, `MainActivity.kt:349`
- **Details:** Clicking `LATER` only clears `viewModel.updateInfo.value = null` in memory. Both `SiferViewModel.init` (every app open) and `UpdateWorker` (every day) will keep prompting for the same version.
- **Improvement:** Persist `dismissed_update_version` in preferences (for silent checks and `UpdateWorker`), while still allowing manual checks in `SettingsScreen` to show it.

---

## 4. Recommended Action Plan for Module 6
1. Fix `Dispatchers.Main` dispatching + progress throttling in `downloadApkWithProgress()`.
2. Add timeouts, `disconnect()`, `.use` stream closing, `.tmp` atomic file write, and `downloadUrl != null` guard.
3. Clean up `isNewerVersion()` tag parsing and remove unused imports/dead code.
4. Optionally add `dismissed_update_version` tracking for `LATER`.
