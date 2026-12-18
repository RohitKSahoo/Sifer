# Task Plan: Sifer Systematic Debugging & Problem Resolution

## Goal
Systematically debug and resolve verified bugs in Sifer one-by-one using the Scientific Debugging Method (Hypothesis -> Root-Cause -> Implementation -> Verification via Gradle compilation).

## Current Phase
Phase 5: Delivery & Complete

## Phases

### Phase 1: BootReceiver Process Lifecycle Fix (Critical)
- [x] Fix: Use `goAsync()` with coroutine completion in `BootReceiver` so Android OS does not kill geofence re-registration on boot
- [x] Verify: Compile Kotlin and confirm clean receiver lifecycle
- **Status:** complete

### Phase 2: ActionEngine Edge Cases & Disabled Zone Protection (High/Critical)
- [x] Fix: In `ActionEngine.enterZone()`, check database to ensure zone is valid and enabled before applying silence
- [x] Fix: Guard `saveCurrentState()` so it never saves when current ringer mode is already `RINGER_MODE_SILENT`
- [x] Verify: Compile Kotlin and check zone state validation
- **Status:** complete

### Phase 3: AddHavenScreen MapView Lifecycle, Leaks & Photon URL Encoding (High/Medium)
- [x] Fix: Add `mapView.onDetach()` in `DisposableEffect.onDispose` to release tile download threads and tile cache
- [x] Fix: Use `URLEncoder.encode(trimmedQuery, "UTF-8")` for Photon API search query
- [x] Fix: Restore default GPU hardware acceleration for `MapView` (`setLayerType(View.LAYER_TYPE_HARDWARE, null)` or remove software override)
- [x] Verify: Compile Kotlin and test map creation
- **Status:** complete

### Phase 4: Permissions & Background Location Flow (High)
- [x] Fix: Direct background location request to application details settings on Android 11+ (API 30+) to avoid OS silent rejection
- [x] Verify: Verify permission handling across SDK levels
- **Status:** complete

### Phase 5: Codebase Cleanup & Compilation Final Verification
- [x] Remove unused `ZonesScreen.kt` dead code to eliminate maintenance burden
- [x] Run full project compilation (`compileDebugKotlin`) to guarantee zero compilation errors
- **Status:** complete

## Decisions Made
| Decision | Rationale |
|----------|-----------|
| Fix critical background/audio bugs first | Audio and geofencing are the core functional purpose of Sifer. |
| Use `goAsync()` in `BootReceiver` | Native Android mechanism for async work in broadcast receivers. |

## Errors Encountered
| Error | Attempt | Resolution |
|-------|---------|------------|
| None | 1 | N/A |


## Decisions Made
| Decision | Rationale |
|----------|-----------|
| Systematic Bug-Hunter audit | Categorize by risk level with exact code pointers and root causes. |

## Errors Encountered
| Error | Attempt | Resolution |
|-------|---------|------------|
| None | 1 | N/A |


## Decisions Made
| Decision | Rationale |
|----------|-----------|
| Modular docs in `docs/` + clean `README.md` | Keeps main README clean while providing deep architecture, setup, and action engine reference docs. |
| Use exact package names and Kotlin symbols | Prevents docs drift and makes code clickable and verifiable. |

## Errors Encountered
| Error | Attempt | Resolution |
|-------|---------|------------|
| None | 1 | N/A |
