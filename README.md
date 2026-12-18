# 🛡️ Sifer (v4.2.1)

> **Location-aware contextual sound profile automation for Android.**  
> *For when your phone forgets it's in class and your reels become the main lecture.*

Sifer automatically manages your phone’s sound environment based on where you are. Define geographical zones called **Havens** (classrooms, libraries, offices, or study spaces), and Sifer handles the rest: silencing ringers, muting media, or enabling Do Not Disturb upon arrival, and seamlessly restoring your original sound levels when you depart.

---

## 📱 Screenshots

<table align="center">
  <tr>
    <td align="center">
      <img src="assets/Homepage.png" width="250"/><br/>
      <b>Home Dashboard</b>
    </td>
    <td width="20"></td>
    <td align="center">
      <img src="assets/Havenpage.png" width="250"/><br/>
      <b>Add Haven</b>
    </td>
    <td width="20"></td>
    <td align="center">
      <img src="assets/Settingpage.png" width="250"/><br/>
      <b>Settings & Rules</b>
    </td>
  </tr>
</table>

---

## ✨ Features

- 📍 **Havens (Geofenced Zones)**: Create circular boundaries on the map with adjustable radius (50m to 500m) and Photon API instant search auto-complete.
- 🔇 **Contextual Sound Rules**:
  - **Do Not Disturb**: Enables system priority DND with granular silence.
  - **Vibrate Toggle**: Sets ringer mode to vibrate inside selected zones.
  - **Media Mute**: Locks `STREAM_MUSIC` volume to 0 to prevent rogue media playback.
- ⚡ **Instant Proximity Sync**: Blends hardware geofence triggers with high-accuracy GPS proximity checks to eliminate activation delay.
- 🔄 **Atomic State Restoration**: Caches initial ringer mode and stream volumes before entering a Haven, restoring them when all Havens are cleared.
- 🔔 **High-Priority Transition Alerts**: Delivers entry/exit notifications through a dedicated alert channel that cuts through DND.
- 🚀 **App Exclusion Bypass**: Notification listener service allows whitelisted critical apps (e.g. calls, emergency contacts) to bypass silence.
- 🔋 **Battery Efficient**: Hardware-assisted geofencing via Google Play Services Location API.
- 🔒 **Privacy-First Mapping**: Uses OpenStreetMap (`osmdroid`) with zero third-party map tracking.
- 📦 **In-App OTA Updates**: Automated background release checks with direct GitHub APK download and install support.

---

## 🏗️ Architecture & Tech Stack

```
Presentation: Jetpack Compose (Material 3) + MVVM (AndroidViewModel)
Database:     Room Database (SQLite with Kotlin Flows)
Location:     Google Play Services Location (GeofencingClient & FusedLocationProviderClient)
Mapping:      OSMdroid (OpenStreetMap) + Photon Geocoding API
Background:   Android WorkManager (UpdateWorker) + BroadcastReceivers + NotificationListenerService
```

For deeper architectural diagrams and component specifications, read the [Architecture Guide](docs/ARCHITECTURE.md) and [Action Engine Pipeline](docs/ACTION_ENGINE.md).

---

## 🚀 Getting Started

### Requirements
- Android 8.0 (API Level 26) or higher.
- Location permissions (`ACCESS_FINE_LOCATION` and `ACCESS_BACKGROUND_LOCATION`).
- Do Not Disturb policy access (`ACCESS_NOTIFICATION_POLICY`).
- Battery Optimization exemption (recommended for reliable background geofencing).

### Installation
- **Direct Download**: Grab the latest APK release from [GitHub Releases](https://github.com/RohitKSahoo/sifer/releases).
- **Build from Source**: Follow instructions in the [Developer Setup Guide](docs/SETUP.md).

```bash
# Build debug APK
./gradlew assembleDebug
```

---

## 📚 Documentation Index

- [Architecture & System Design](docs/ARCHITECTURE.md) — Comprehensive technical overview of layers, components, and data flow.
- [Action Engine & State Machine](docs/ACTION_ENGINE.md) — Deep-dive into sound control rules, triggers, and state restoration.
- [Developer Setup & Build Guide](docs/SETUP.md) — Prerequisites, build instructions, and release signing.
- [Changelog](CHANGELOG.md) — Version history and release notes.

---

## 👤 Author

**Rohit K Sahoo**  
GitHub: [@RohitKSahoo](https://github.com/RohitKSahoo)

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
