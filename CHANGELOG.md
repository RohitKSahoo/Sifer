# CHANGELOG — Sifer

## 2026-12-18

### v4.3.0
#### Added
- **Foreground Location Monitor (`SiferMonitorService`)**: Real `foregroundServiceType="location"` service alongside `GeofencingClient` for reliable background entry/exit detection.
- **Quick Settings Tile (`SiferTileService`)**: Toggle Sifer protection directly from the Android notification shade (with monochrome `SIfer.svg` icon, bidirectional sync, and Android 13+ pin prompt in Settings).
- **GitHub In-App Updater Upgrade**: ETag caching (`304 Not Modified`), 6h cooldown, strict SemVer comparison, ABI-aware APK selection, SHA-256 verification, "Skip Version" & "Download Manually" actions, and single-notification deduplication.
- **Live Map Radius Preview**: Real-time geofence radius preview circle on `AddHavenScreen`.
- **Deferred (Just-in-Time) Permissions**: Immediate access to explore the app on launch, with a compact neobrutalist `PermissionSetupDialog` and contextual prompts when creating Havens or enabling protection.
#### Fixed
- **Geofencing & Lifecycle**: Added `goAsync()` in `GeofenceBroadcastReceiver`, `MY_PACKAGE_REPLACED` / quickboot restoration in `BootReceiver`, and `exported="false"` security hardening.
- **Audio & DND Engine**: Fixed Vibrate mode restoration, Media Mute toggle-off restoration, pre-existing Silent/DND preservation, and `SiferNotificationListener` ongoing/summary filtering + cooldown.
- **UI & Navigation**: Fixed `MapView` bleeding onto `HomeScreen`, redesigned bottom navigation as a transparent neobrutalist floating dock, fixed `SETUP REQUIRED` yellow card contrast, and added `BackHandler` for `ExcludedAppsScreen`.

## 2026-04-11

### Iteration 16
#### Modified
- **Home UI Cleanup**: Removed "System Logs" section to simplify the main dashboard.
- **Settings UI Cleanup**: Removed legacy "SYSTEM_CONFIG" badge and "SETTINGS" headers to reduce visual clutter.
- **Diagnostics Removal**: Removed the "DIAGNOSTICS" section and simulation buttons, streamlining the production settings interface.

### Iteration 15
#### Added
- **Event-Based Notifications**: Real-time entry and exit alerts (e.g., "Entered Home - Phone silenced") using a high-priority channel that bypasses DND.
- **Simulate Entry/Exit Buttons**: New diagnostic tools in Settings to test Haven transitions and notification styles manually.
#### Fixed
- **Instant Proximity Sync**: Eliminated delays in activation by forcing high-accuracy GPS sync immediately when a Haven is toggled on.
- **Phantom Silencing**: Implemented a validation layer to prevent deleted or disabled Havens from affecting device state.
- **UI Interaction Polish**: Removed dark hover/click overlays on all settings buttons to maintain a clean Neo-Brutal aesthetic.
- **Task Compilation Fix**: Resolved unresolved reference errors by implementing a custom `awaitResult` coroutine extension for Google Play Services Tasks.
#### Modified
- **Search Engine Upgrade**: Integrated Photon API for "as-you-type" location suggestions with local biasing.
- **Compact UI Overhaul**: Streamlined the map search and Haven input fields to maximize map visibility.
- **Smart Auto-Fill**: Location selection now automatically updates the Haven name and precision zooms the map.

### Iteration 14
#### Fixed
- **Animation Performance:** Implemented hardware-accelerated transitions for `HorizontalPager` using `graphicsLayer` to eliminate lag during tab switching.
- **Grid Optimization:** Updated `GridBackground` to use `drawWithCache`, preventing redundant re-draws and improving overall UI responsiveness.
#### Modified
- **Branding Polish:** Further refined the "SIFER" logo with 36sp ExtraBold Sans-Serif font and 6sp tactical letter spacing.

### Iteration 13
#### Modified
- **Header Typography:** Enhanced the centered "SIFER" branding with increased font size (32sp) and bolder weight. Applied Monospace fonts to versioning and status indicators for a technical aesthetic.

### Iteration 12
#### Fixed
- **Notification Bar Visibility:** Forced `SystemBarStyle.light` in `MainActivity` to ensure system icons (clock, battery) are visible against the app's white header.
#### Modified
- **Serial Header:** Redesigned the top bar with industrial version tagging `[v4.0.2]` and live `ONLINE` status.
- **Iconic Navigation:** Transitioned to a label-free navigation bar with oversized (32dp) icons and tactical active indicators.
- **Settings Footer:** Replaced mockup text with a functional GitHub link (`RohitKSahoo`).

### Iteration 11
#### Modified
- **Header Refinement:** Centered the "SIFER" branding and removed redundant menu and profile icons for a cleaner, focused experience.
- **Settings Footer:** Replaced technical mockup text with a functional GitHub link to the developer's profile (RohitKSahoo).
- **Navigation UI:** Fully transitioned to icon-only navigation with increased touch targets.
#### Fixed
- **Input Contrast:** Guaranteed black text visibility in the "Haven Name" and "Search" fields on the map page.

### Iteration 10
#### Added
- **Paper Grid UI:** Implemented a persistent square grid background across all pages.
#### Fixed
- **Navigation UI:** Removed footer labels and increased icon sizes.
#### Modified
- **Rule Layout:** Compressed automation tiles into a single row.

### Iteration 9
#### Modified
- **Quick Tile UI:** Replaced switches with interactive tile cards that highlight in green when active.
- **Native Silent Mode:** Updated DND to use `RINGER_MODE_SILENT`.

### Iteration 8
#### Modified
- **Rule Consolidation:** Consolidated Silence into DND using volume-based silencing.
- **Forced Restoration:** Disabling rules now forces Ring Mode + 50% volume.

### Iteration 7
#### Fixed
- **Volume-Based Silence:** Switched to granular stream control.

### Iteration 6
#### Fixed
- **Atomic State Management:** Prevented original state overwrites.
- **Correct DND Filter:** Switched to PRIORITY filter.

### Iteration 5
#### Fixed
- **Rule Independence:** Decoupled Silence and DND.
- **Real-Time Restore:** Instant restoration of system state.

### Iteration 4
#### Added
- **Status Notification:** Persistent protection notification.

### Iteration 3
#### Fixed
- **Dark Mode Fix:** Forced black text for high-contrast legibility.

### Iteration 2
#### Fixed
- **Map Interaction:** Disabled horizontal swipe.
- **Map Performance:** Increased thread count.

### Iteration 1
#### Fixed
- **Map Foundation:** Single-Host AndroidView model fix.
