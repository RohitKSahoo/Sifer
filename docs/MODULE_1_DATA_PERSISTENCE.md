# Module 1 Audit: Data & Persistence

**Files Covered:**
- `app/src/main/java/com/rohit/sifer/data/Zone.kt`
- `app/src/main/java/com/rohit/sifer/data/ZoneDao.kt`
- `app/src/main/java/com/rohit/sifer/data/AppDatabase.kt`
- `app/src/main/res/xml/backup_rules.xml` & `app/src/main/res/xml/data_extraction_rules.xml`
- `SharedPreferences` (`"sifer_prefs"`) usage across `ActionEngine.kt`, `BootReceiver.kt`, `SiferNotificationListener.kt`, `SiferViewModel.kt`

---

## 1. Current Implementation Summary
- **Room Database (`AppDatabase`)**: Single entity `Zone` (`zones` table: `id`, `name`, `latitude`, `longitude`, `radius`, `isEnabled`), version `1`, `exportSchema = false`.
- **DAO (`ZoneDao`)**: `getAllZones(): Flow<List<Zone>>`, `insertZone(zone): Long`, `deleteZone(zone)`, `updateZone(zone)`, `getZoneById(id): Zone?`.
- **`SharedPreferences` (`"sifer_prefs"`)**: Accessed directly in 4 separate classes using raw string keys for service state (`service_enabled`, `auto_start_on_boot`), global rules (`rule_dnd`, `rule_vibrate`, `rule_media_mute`), excluded apps (`excluded_apps`), and active runtime state (`active_zone_ids`, `is_managing_audio`, `saved_ringer_mode`, `saved_ring_volume`, `saved_media_volume`).

---

## 2. Bugs & Architectural Flaws

### B1. Auto-Backup can restore stale runtime state across reinstalls/devices
- **Where:** `AndroidManifest.xml:19–21`, `backup_rules.xml`, `data_extraction_rules.xml`
- **Problem:** `android:allowBackup="true"` is enabled with default/commented-out backup rules. Runtime session state (`active_zone_ids`, `is_managing_audio`, `saved_ringer_mode`) lives in the same `sifer_prefs` file as user settings (`rule_dnd`, `excluded_apps`). Restoring a backup on a fresh install can restore `is_managing_audio = true` and stale `active_zone_ids` when no geofences are registered.
- **Fix:** Split `sifer_prefs` into:
  - `sifer_settings` (user rules, excluded apps, auto-start) — allowed in backup.
  - `sifer_runtime_state` (`active_zone_ids`, `is_managing_audio`, `saved_*`) — explicitly excluded in `backup_rules.xml` and `data_extraction_rules.xml`.

### B2. Raw `SharedPreferences` keys scattered across 4 classes
- **Where:** `ActionEngine.kt`, `BootReceiver.kt`, `SiferNotificationListener.kt`, `SiferViewModel.kt`
- **Problem:** Keys like `"service_enabled"`, `"active_zone_ids"`, `"excluded_apps"`, `"rule_dnd"`, `"auto_start_on_boot"` are hardcoded string literals in multiple files. A single typo causes silent misbehavior, and `SiferViewModel` caches `mutableStateOf` values that don't automatically reflect background updates.
- **Fix:** Create a single `SiferPreferences` repository/wrapper class in `data/` with typed getters/setters, constants, and optional `StateFlow` / listener support.

### B3. `AppDatabase` has `exportSchema = false` and no migration setup
- **Where:** `AppDatabase.kt:8`
- **Problem:** Disabling schema export (`exportSchema = false`) prevents Room from tracking schema history. Any future schema update (e.g., adding per-zone rules or timestamps) without an explicit `Migration` will crash existing users' apps on update.
- **Fix:** Enable `exportSchema = true`, configure `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` in `app/build.gradle.kts`, and add explicit `Migration` objects for any future version bump.

### B4. Missing direct `suspend` queries in `ZoneDao`
- **Where:** `ZoneDao.kt:8–9`, callers in `BootReceiver.kt:27`, `ActionEngine.kt:227`, `SiferViewModel.kt:242`
- **Problem:** Background components call `zoneDao.getAllZones().first()` on a Room `Flow` just to read a one-shot list.
- **Fix:** Add `suspend fun getAllZonesOnce(): List<Zone>` and `suspend fun getEnabledZonesOnce(): List<Zone>` to `ZoneDao` for background callers, keeping `Flow<List<Zone>>` for UI observation.

---

## 3. Edge Cases & Improvements

### E1. Unvalidated `Zone` inputs & unstable ordering
- **Where:** `Zone.kt:7–14`, `ZoneDao.kt:8`
- **Details:** `Zone` has no `createdAt` or `sortOrder`, so `SELECT * FROM zones` relies on SQLite rowid ordering. There is also no domain validation on `name` (blank), `latitude`/`longitude` bounds, or `radius` (`<= 0`).
- **Improvement:** Order by `id DESC` or `createdAt DESC` in `ZoneDao`, and validate coordinates/radius/name before `insertZone`.

### E2. Global-only rules vs. Per-Zone customization
- **Where:** `Zone.kt`, `sifer_prefs`
- **Details:** Currently `rule_dnd`, `rule_vibrate`, and `rule_media_mute` are global for all Havens (e.g., you can't have "Office = Vibrate + Media Mute" and "Library = DND").
- **Improvement:** Once core reliability is fixed, consider adding optional per-zone override fields to `Zone` with a Room `Migration(1, 2)`.

---

## 4. Recommended Action Plan for Module 1
1. Centralize `sifer_prefs` into a `SiferPreferences` class and separate runtime state from user settings (excluding runtime state from `backup_rules.xml` / `data_extraction_rules.xml`).
2. Add `suspend` one-shot queries (`getAllZonesOnce()`, `getEnabledZonesOnce()`) to `ZoneDao`.
3. Enable Room schema export (`exportSchema = true`) before making any future `Zone` table changes.
