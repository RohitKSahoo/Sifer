# Sifer Action Engine & Trigger Pipeline

The **Action Engine** ([ActionEngine.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/ActionEngine.kt)) is the state machine and policy coordinator in Sifer. It governs when and how audio streams, system DND filters, and notification alerts are altered.

---

## 1. Trigger Sources

`ActionEngine` receives events from three primary triggers:

1. **Hardware / OS Geofence Events**:
   - `GeofencingClient` detects boundary transition → `GeofenceBroadcastReceiver` → `enterZone(zoneId)` or `exitZone(zoneId)`.
2. **Immediate Proximity GPS Sync (`refreshCurrentState`)**:
   - Triggered on app launch or when a Haven is toggled on in the UI.
   - Queries `FusedLocationProviderClient` (`PRIORITY_HIGH_ACCURACY`) and checks distance via `Location.distanceBetween`.
   - Prevents delays where an Android geofence might not immediately fire if the user created a Haven while already standing inside it.
3. **Manual Override**:
   - User disables protection from the master switch or notification action → `stopServiceManually()`.

---

## 2. State Machine Diagram

```
                 [ User Outside Haven ]
                           │
             enterZone() / Proximity Trigger
                           ▼
             ┌───────────────────────────┐
             │  Save current audio state │ (only if activeZones.size == 1)
             │  - saved_ringer_mode      │
             │  - saved_ring_volume      │
             │  - saved_media_volume     │
             └─────────────┬─────────────┘
                           │
                           ▼
             ┌───────────────────────────┐
             │ Send Entry Notification   │ (High-priority alert channel)
             │ Apply Sound Rules:        │
             │ - Ringer: Silent/Vibrate  │
             │ - Stream: Media mute (0)  │
             │ - DND: Priority filter    │
             └─────────────┬─────────────┘
                           │
                           ▼
                 [ Inside Haven Active ]
                           │
             exitZone() / Out of Proximity
                           ▼
                    activeZones.isEmpty()?
                    ├── No  ──> Re-apply active rules
                    └── Yes ──> ┌───────────────────────────┐
                                │ restoreToDefaultRing()    │
                                │ - Restore saved volumes   │
                                │ - Restore saved ringer    │
                                │ - Disable DND filter      │
                                │ - Send Exit Notification  │
                                └───────────────────────────┘
```

---

## 3. Audio & Stream Control Matrix

| Rule Key | Condition | Audio Manager Action |
|----------|-----------|----------------------|
| `rule_dnd` = true | Inside Haven | `audioManager.ringerMode = RINGER_MODE_SILENT` & `INTERRUPTION_FILTER_PRIORITY` |
| `rule_vibrate` = true | Inside Haven (if DND disabled) | `audioManager.ringerMode = RINGER_MODE_VIBRATE` |
| `rule_media_mute` = true | Inside Haven | `audioManager.setStreamVolume(STREAM_MUSIC, 0, 0)` |
| `service_enabled` = false | Manual toggle off | Full audio restoration + cancel status notification |

---

## 4. Priority Bypass (Notification Whitelist)

When a user whitelists critical apps (e.g., Phone, Messaging, Slack) in `ExcludedAppsScreen`:

1. [SiferNotificationListener.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/SiferNotificationListener.kt) intercepts the `StatusBarNotification`.
2. Checks if `isServiceEnabled` and `activeZones.isNotEmpty()`.
3. If package matches `prefs.getStringSet("excluded_apps")`, it directly triggers `triggerBypassAlert()`.
4. An audible notification tone is played with `AudioAttributes.USAGE_ALARM` (which cuts through DND silencing) and a 500ms haptic vibration pulse.

---

## 5. Phantom Silencing Prevention

To guarantee that deleted or disabled Havens never orphan the phone in silent mode:

- `validateActiveZones()` runs during each state refresh.
- Compares cached active IDs against active entities in `ZoneDao`.
- Purges inactive or deleted zone IDs from `sifer_prefs` and automatically triggers `restoreToDefaultRing()` if no valid Havens remain active.
