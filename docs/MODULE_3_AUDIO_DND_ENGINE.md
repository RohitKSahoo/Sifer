# Module 3 Audit: Audio, DND & Notification Override Engine

**Files Covered:**
- `app/src/main/java/com/rohit/sifer/logic/ActionEngine.kt`
- `app/src/main/java/com/rohit/sifer/logic/SiferNotificationListener.kt`
- Stray file: `logic/ActionEngine.kt` (outside Gradle source set)
- Related wiring: `app/src/main/AndroidManifest.xml` (lines 63–71), `app/src/main/java/com/rohit/sifer/ui/SiferViewModel.kt`

---

## 1. Current Implementation Summary
- **`ActionEngine`**:
  - Maintains `active_zone_ids` in `sifer_prefs` (`SharedPreferences`).
  - On first zone entry (`activeZones.size == 1`), snapshots `ringerMode`, `STREAM_RING` volume, and `STREAM_MUSIC` volume (`saveCurrentState()`), posts a priority entry alert (`showEntryNotification()`), applies DND / Vibrate / Media Mute (`applyRules()`), and updates the ongoing status notification (`updateStatusNotification()`).
  - On last zone exit (`activeZones.isEmpty()`), restores saved audio/DND settings (`restoreToDefaultRing()`) and posts an exit notification.
  - Provides `refreshCurrentState()` to validate active zones against Room and run a one-shot `FusedLocationProviderClient` proximity check.
- **`SiferNotificationListener`**:
  - `NotificationListenerService` that checks if `service_enabled` is true and `active_zone_ids` is non-empty; if `sbn.packageName` is in `excluded_apps`, plays the default notification ringtone via `AudioAttributes.USAGE_ALARM` and vibrates for 500ms.

---

## 2. Bugs & Root Causes

### B1. Toggling "Media Mute" OFF while inside a Haven leaves media muted
- **Where:** `ActionEngine.kt:288–314` (`applyRules()`)
- **Problem:** `applyRules()` has `if (mediaMuteRule) { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }` with **no `else` branch**. If the user disables Media Mute in `HomeScreen` while inside a Haven, `refreshCurrentState()` calls `applyRules()`, which does nothing for `STREAM_MUSIC`—media stays muted until they physically leave the zone.
- **Fix:** Track whether Sifer muted media (`did_mute_media` boolean in prefs). If `mediaMuteRule` is false and `did_mute_media` is true, restore `STREAM_MUSIC` to `saved_media_volume` and clear `did_mute_media`.

### B2. `restoreToDefaultRing()` breaks `RINGER_MODE_VIBRATE` by setting `STREAM_RING` volume
- **Where:** `ActionEngine.kt:339–344, 370–372`
- **Problem:** When the user's phone is in Vibrate mode before entering a Haven, `STREAM_RING` volume is `0`. `saveCurrentState()` substitutes `maxVolume / 2` (or a stale `saved_ring_volume`). On exit, `restoreToDefaultRing()` sets `audioManager.ringerMode = RINGER_MODE_VIBRATE` and immediately calls `audioManager.setStreamVolume(AudioManager.STREAM_RING, savedRingVolume, 0)`. On Android, setting `STREAM_RING > 0` **forces the ringer mode back to `RINGER_MODE_NORMAL`**, breaking the user's Vibrate preference.
- **Fix:** Only restore `STREAM_RING` volume when `savedRinger == AudioManager.RINGER_MODE_NORMAL`.

### B3. `saveCurrentState()` & `restoreToDefaultRing()` overwrite user's pre-existing Silent/DND/Media state
- **Where:** `ActionEngine.kt:333–337, 346, 373, 381–386`
- **Problem:**
  1. If the user's phone was *already* intentionally on `RINGER_MODE_SILENT` before entering a Haven, `saveCurrentState()` ignores it and falls back to `RINGER_MODE_NORMAL` (or a stale previous value), unexpectedly turning the ringer ON when they leave.
  2. `restoreToDefaultRing()` unconditionally resets `STREAM_MUSIC` to `saved_media_volume` even when `mediaMuteRule` was OFF and the user intentionally changed their media volume while inside the Haven.
  3. System DND filter (`notificationManager.currentInterruptionFilter`) is never saved before enabling DND—exiting always forces `INTERRUPTION_FILTER_ALL`, cancelling any DND schedule the user already had active.
- **Fix:**
  - Snapshot `currentInterruptionFilter` alongside `ringerMode` (only guard against Sifer's own `is_managing_audio == true` flag, not `RINGER_MODE_SILENT`).
  - Only save/restore `STREAM_MUSIC` when `mediaMuteRule` actually mutes it.
  - Restore `saved_interruption_filter` on exit instead of hardcoding `INTERRUPTION_FILTER_ALL`.

### B4. `applyRules()` forces `RINGER_MODE_NORMAL` when both DND and Vibrate rules are OFF
- **Where:** `ActionEngine.kt:299–303`
- **Problem:** If a user enables only `rule_media_mute` (with `rule_dnd = false` and `rule_vibrate = false`), `applyRules()` hits the `else` branch and sets `audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL`, overriding the user's phone if it was on Vibrate or Silent.
- **Fix:** Only modify `ringerMode` when `dndRule` or `vibrateRule` is true; if both are false (and Sifer previously changed `ringerMode`), restore the saved `ringerMode`.

### B5. Async race between `enterZone()`, `showEntryNotification()`, and `applyRules()`
- **Where:** `ActionEngine.kt:61–85, 145–165`
- **Problem:** `enterZone()` launches `CoroutineScope(Dispatchers.IO).launch`, inside which `showEntryNotification()` launches a *second* unawaited `CoroutineScope(Dispatchers.IO).launch`, while `applyRules()` runs immediately on line 81. DND can be activated before `showEntryNotification()` finishes querying Room and posting the notification. Additionally, `exitZone()` runs synchronously on the caller's thread while `enterZone()` and `refreshCurrentState()` run on `Dispatchers.IO`, creating potential `SharedPreferences` `apply()` races.
- **Fix:** Use a single `kotlinx.coroutines.sync.Mutex` (or serialized single-thread dispatcher) inside `ActionEngine`, make `enterZone` / `exitZone` / `refreshCurrentState` `suspend` functions, await `showEntryNotification()` *before* calling `applyRules()`, and use `.commit()` when persisting critical state from background receivers.

### B6. `updateStatusNotification()` lacks `POST_NOTIFICATIONS` permission check (Android 13+)
- **Where:** `ActionEngine.kt:388–416`
- **Problem:** `sendAlertNotification()` checks `Manifest.permission.POST_NOTIFICATIONS` on Android 13+ (API 33+), but `updateStatusNotification()` calls `notificationManager.notify(1001, notification)` without checking.
- **Fix:** Reuse the same `hasPostNotificationsPermission()` guard before calling `notificationManager.notify(...)`.

### B7. `SiferNotificationListener` fires on ongoing, group-summary, and silent notifications—and overlaps audio
- **Where:** `SiferNotificationListener.kt:17–72`
- **Problem:**
  1. `onNotificationPosted(sbn)` triggers `triggerBypassAlert()` for *every* notification from an excluded app, including `isOngoing` notifications (e.g., active call, media player, WhatsApp Web), `FLAG_GROUP_SUMMARY` notifications (causing double alerts per message), and silent/low-priority channels.
  2. Multiple notifications arriving together start overlapping `Ringtone` instances that are never stopped.
  3. It plays an `USAGE_ALARM` sound even if `rule_dnd` is OFF (e.g., only `rule_media_mute` is active, so the phone is already in Normal ringer mode—playing both the normal notification sound and an extra alarm sound).
- **Fix:**
  - Ignore `sbn.isOngoing`, `(sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0`, and notifications with `Notification.PRIORITY_MIN` / silent channels.
  - Only trigger bypass alert when Sifer is actively suppressing notifications (`rule_dnd` is enabled or `currentInterruptionFilter != INTERRUPTION_FILTER_ALL` / `ringerMode == RINGER_MODE_SILENT`).
  - Add a 1.5–2s cooldown debounce and stop any previously playing `Ringtone` instance before playing a new one.

### B8. Stray duplicate `logic/ActionEngine.kt` at repository root
- **Where:** `d:\Projects\Sifer\logic\ActionEngine.kt`
- **Problem:** An old 52-line prototype sits outside `app/src/main/java/...`. It is not part of the Gradle build and creates confusion during searches/edits.
- **Fix:** Delete `d:\Projects\Sifer\logic\ActionEngine.kt`.

---

## 3. Edge Cases & Improvements

### E1. Overlapping Zones & Exit Notification Clarity
- **Where:** `ActionEngine.kt:94–100, 162, 167–173`
- **Details:** Entry notification uses a fixed ID (`2001`), so entering two overlapping zones overwrites the first notification; exit notification (`2002`) only fires when `activeZones.isEmpty()` and says `"Left Haven"` without the zone name.
- **Improvement:** Pass the exited zone's name when appropriate, or use distinct notification IDs if multi-zone alerts are desired.

### E2. `refreshCurrentState()` + `validateActiveZones()` Silent Restoration
- **Where:** `ActionEngine.kt:120–142`
- **Details:** If `validateActiveZones()` removes the last active zone (because it was deleted/disabled) and `location` is `null` (indoors/GPS off), `restoreToDefaultRing()` runs on line 138 without `showExitNotification()`. Also, if `checkProximityToZones()` detects exit, `showExitNotification()` fires on IO thread *before* `restoreToDefaultRing()` runs on Main thread.
- **Improvement:** Run `restoreToDefaultRing()` *before* `showExitNotification()`, and ensure both happen consistently whenever `activeZones` transitions from non-empty to empty.

### E3. `SiferNotificationListener` Unbinding / Rebinding
- **Where:** `SiferNotificationListener.kt:15`
- **Details:** On some OEMs or after app crashes/updates, Android's `NotificationListenerService` can become unbound until reboot or toggle. Also `import android.app.NotificationManager` on line 3 is unused.
- **Improvement:** Remove unused import, log `onListenerConnected()` / `onListenerDisconnected()`, and call `NotificationListenerService.requestRebind(...)` when appropriate if permission is granted.

---

## 4. Recommended Action Plan for Module 3
1. **Immediate (Correctness):**
   - Fix `STREAM_RING` restoration when `savedRinger == RINGER_MODE_VIBRATE`, and save/restore `currentInterruptionFilter`.
   - Fix `applyRules()` so disabling `rule_media_mute` restores media volume, and having both `rule_dnd` and `rule_vibrate` disabled doesn't force `RINGER_MODE_NORMAL`.
   - Filter `isOngoing` / `FLAG_GROUP_SUMMARY` / non-DND cases + add debounce in `SiferNotificationListener`.
2. **Concurrency & Hygiene:**
   - Serialize `ActionEngine` state transitions with a `Mutex` and `suspend` functions; await `showEntryNotification()` before `applyRules()`.
   - Add `POST_NOTIFICATIONS` check to `updateStatusNotification()`.
   - Delete stray `d:\Projects\Sifer\logic\ActionEngine.kt`.
