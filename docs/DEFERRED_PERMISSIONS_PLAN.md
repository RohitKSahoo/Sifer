# Implementation Plan: Deferred (Just-in-Time) Permissions

**Goal:** Let users enter and explore Sifer immediately on first launch without an upfront 6-card permission wall, and request permissions contextually when they create a Haven or activate protection.

## 1. Remove Hard Onboarding Gate (`MainActivity.kt`)
- Remove the `if (!isOnboardingComplete)` blocker so `MainContainer` opens directly on `HomeScreen`.
- Keep `ON_RESUME` calling `viewModel.refreshPermissionStates()`.
- Run `viewModel.onPermissionsGrantedSync()` via `LaunchedEffect(hasLocation, hasBgLocation, hasDnd, hasPostNotif)` whenever core permissions transition to granted.

## 2. Compact Neobrutalist Permission Dialog (`PermissionSetupDialog`)
- Replace the full-screen 6-item list with a compact neobrutalist `Dialog` showing only the **core** requirements:
  1. **Location (Precise + Always Allow)** — combined into one smart row:
     - Step 1: Requests `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` via runtime launcher (with Settings fallback on repeated denial).
     - Step 2 (once Precise is granted): Opens App Location Settings for `"Allow all the time"` (`ACCESS_BACKGROUND_LOCATION` on API 29+).
  2. **Do Not Disturb Access** — opens `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`.
  3. **Notifications (API 33+)** — requests `POST_NOTIFICATIONS` (optional/recommended on older APIs, auto-satisfied below API 33).
- Header shows a bold `X/3 READY` badge; includes a `LATER` button so the user is never trapped.
- Optional power-user items (**Notification Access** for Excluded Apps, **Unrestricted Battery**) remain in `SettingsScreen` and are surfaced contextually (e.g., `ExcludedAppsScreen` already warns when Notification Access is OFF).

## 3. Contextual Triggers
- **`HomeScreen`:**
  - Shows a compact yellow `NeoBrutalCard` (`"PERMISSIONS NEEDED — X/3 READY"`) with a `"FINISH SETUP"` button whenever core permissions are missing.
  - Tapping `"RESUME PROTECTION"` when core permissions are missing opens `PermissionSetupDialog` instead of silently failing.
- **`AddHavenScreen`:**
  - If `hasLocation == false` when the user opens the Map tab, shows a compact top `"ENABLE GPS"` pill to snap the map to their location.
  - When tapping `"ESTABLISH HAVEN"`, saves the Haven to Room; if `!hasLocation || !hasBgLocation || !hasDnd`, opens `PermissionSetupDialog` before returning so the user can activate background protection for their new Haven immediately.
