# Sifer Setup & Build Guide

This document outlines environment requirements, compilation commands, and release signing setup for **Sifer**.

---

## 1. Prerequisites

- **JDK**: Java Development Kit 11 or 17 (recommended: JDK 17 or 21).
- **Android SDK**:
  - `compileSdk`: 36
  - `minSdk`: 26 (Android 8.0 Oreo)
  - `targetSdk`: 35 (Android 15)
- **Gradle**: 8.13+ (Gradle Wrapper included via `./gradlew`).
- **Android Gradle Plugin (AGP)**: 8.13.2
- **Kotlin**: 2.0.21 (with Compose Compiler 2.0.21 & Google KSP 2.0.21-1.0.25).

---

## 2. Environment Configuration

### Local Properties
Create or verify `local.properties` in the project root:

```properties
sdk.dir=/path/to/your/android-sdk

# Optional: Release signing credentials
signing.storePassword=your_keystore_password
signing.keyAlias=your_key_alias
signing.keyPassword=your_key_password
```

---

## 3. Build & Run Commands

### Development Build (Debug APK)
```bash
# On Linux/macOS
./gradlew assembleDebug

# On Windows (PowerShell)
.\gradlew assembleDebug
```
The resulting APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

### Run Unit Tests
```bash
./gradlew test
```

### Install onto Connected Device / Emulator
```bash
./gradlew installDebug
```

---

## 4. Release Build & Signing

The release build configuration in [app/build.gradle.kts](file:///d:/Projects/Sifer/app/build.gradle.kts) references `../sifer-release-key.jks`.

```bash
# Build production release APK
./gradlew assembleRelease
```
The output APK is generated at:
`app/build/outputs/apk/release/app-release.apk`

---

## 5. Required Device Permissions for Testing

When testing on physical devices or emulators, grant runtime permissions via ADB or the onboarding flow:

```bash
# Location permissions (Fine + Background)
adb shell pm grant com.rohit.sifer android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.rohit.sifer android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant com.rohit.sifer android.permission.ACCESS_BACKGROUND_LOCATION

# Notifications (Android 13+)
adb shell pm grant com.rohit.sifer android.permission.POST_NOTIFICATIONS

# Do Not Disturb access (Opens DND settings page)
adb shell am start -a android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS
```
