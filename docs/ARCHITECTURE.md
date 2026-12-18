# Sifer Architecture & System Design

This document details the architecture, component interaction, and data pipelines powering **Sifer** (v4.2.1 / Code 13).

---

## 1. High-Level Architecture Overview

Sifer is built using the **MVVM (Model-View-ViewModel)** architectural pattern combined with an **event-driven background automation engine**.

```mermaid
graph TD
    UI[Jetpack Compose UI] --> VM[SiferViewModel]
    VM --> GM[GeofenceManager]
    VM --> AE[ActionEngine]
    VM --> UM[UpdateManager]
    VM --> DB[(Room: AppDatabase / ZoneDao)]

    GPS[Google Play Services Geofencing] --> GBR[GeofenceBroadcastReceiver]
    GBR --> AE

    BOOT[BootReceiver] --> GM
    BOOT --> AE

    NOTIF[SiferNotificationListener] --> AE

    AE --> AM[Android AudioManager]
    AE --> NM[Android NotificationManager]
    AE --> PREFS[(SharedPreferences: sifer_prefs)]
```

---

## 2. Layer Breakdown

### A. Presentation Layer (`com.rohit.sifer.ui`)
- **[MainActivity.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/MainActivity.kt)**: Single-activity entry point configuring edge-to-edge system bars, initializing `osmdroid` disk tile cache, and coordinating permissions dialogs.
- **[SiferViewModel.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/ui/SiferViewModel.kt)**: State holder managing Kotlin Flows (`allZones`), reactive permission states, asynchronous update triggers, and atomic UI toggling guarded by a `Mutex`.
- **Screens**:
  - `HomeScreen`: Status overview, active protection badges, and quick toggles.
  - `AddHavenScreen`: Interactive OpenStreetMap (`MapView`) with Photon search API auto-complete and radius configuration.
  - `ZonesScreen`: List of saved Havens with individual activation switches and deletion.
  - `SettingsScreen`: Granular sound rules (DND, Vibrate, Media mute), battery optimization exemptions, and update checks.
  - `ExcludedAppsScreen`: Whitelist applications whose notifications can bypass silencing.
  - `OnboardingPermissionsScreen`: Step-by-step permission onboarding.
- **Design System**: Neo-brutalist aesthetic using `GridBackground`, high-contrast borders, bold typography (`Inter`), and tactical badges.

### B. Logic & Automation Layer (`com.rohit.sifer.logic`)
- **[ActionEngine.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/ActionEngine.kt)**: The central policy executor. Manages entry/exit transitions, atomic audio profile persistence, stream level management (`STREAM_RING`, `STREAM_MUSIC`), system DND filters (`INTERRUPTION_FILTER_PRIORITY`), and persistent status notifications.
- **[GeofenceManager.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/GeofenceManager.kt)**: Handles registration and deregistration of circular boundaries with Google Play Services `GeofencingClient`.
- **[GeofenceBroadcastReceiver.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/GeofenceBroadcastReceiver.kt)**: Receives transition intents (`GEOFENCE_TRANSITION_ENTER` / `GEOFENCE_TRANSITION_EXIT`) and forwards them to `ActionEngine`.
- **[BootReceiver.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/BootReceiver.kt)**: Automatically re-registers all enabled Havens into `GeofenceManager` and verifies initial location proximity upon device boot.
- **[SiferNotificationListener.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/SiferNotificationListener.kt)**: Listens for incoming system notifications to trigger audio/vibration bypass alerts for user-whitelisted apps while in a Haven.
- **[UpdateManager.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/UpdateManager.kt)** & **[UpdateWorker.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/logic/UpdateWorker.kt)**: Background release checking against GitHub Releases API and direct OTA APK installation through `FileProvider`.

### C. Data Layer (`com.rohit.sifer.data`)
- **[Zone.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/data/Zone.kt)**: Room entity representing a Haven (`id`, `name`, `latitude`, `longitude`, `radius`, `isEnabled`).
- **[ZoneDao.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/data/ZoneDao.kt)**: Data access object exposing reactive `Flow<List<Zone>>` queries, insert, update, and delete operations.
- **[AppDatabase.kt](file:///d:/Projects/Sifer/app/src/main/java/com/rohit/sifer/data/AppDatabase.kt)**: Room database singleton.

---

## 3. Core Lifecycle & State Restoration

To prevent destructive audio loss, `ActionEngine` executes a non-destructive state capture:

1. **Haven Entry**:
   - When entering the first active haven (`activeZones.size == 1`), the system captures `saved_ringer_mode`, `saved_ring_volume`, and `saved_media_volume` into `sifer_prefs`.
   - The flag `is_managing_audio` is set to `true`.
   - Rules are applied: Ringer mode adjusted (Silent or Vibrate), Media muted (if enabled), and DND priority filter enabled.
   - High-priority notification posted on `sifer_priority_alerts_v2` channel (bypassing DND so user gets visual/haptic entry confirmation).

2. **Haven Exit**:
   - When all havens are exited (`activeZones.isEmpty()`), `restoreToDefaultRing()` restores exact original stream volumes and ringer mode.
   - `is_managing_audio` reset to `false`.
   - An exit confirmation notification is dispatched.

---

## 4. Key Permissions & Security Model

| Permission | Purpose |
|------------|---------|
| `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION` | Geofence center calculation & immediate proximity resolution |
| `ACCESS_BACKGROUND_LOCATION` | Passive background geofence trigger support |
| `ACCESS_NOTIFICATION_POLICY` | System Do Not Disturb (DND) filter alteration |
| `MODIFY_AUDIO_SETTINGS` | Stream volume & ringer mode adjustment |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Prevents OEM battery kills from terminating geofence listeners |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Intercepts notifications from whitelisted priority apps |
| `REQUEST_INSTALL_PACKAGES` | In-app self-update installation |
