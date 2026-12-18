<p align="center">
  <img src="docs/icon.png" alt="HND-OSS icon" width="140">
</p>

<h1 align="center">HND-OSS</h1>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+">
  <img src="https://img.shields.io/badge/Kotlin-2.4.20-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Compose%20Material%203%20Expressive-3A82FF?logo=jetpackcompose&logoColor=white" alt="Compose Material 3 Expressive">
  <img src="https://img.shields.io/badge/package-dev.nocrypt.hndoss-2B65E6" alt="Package">
  <a href="https://github.com/NoCrypt/hnd-oss/actions/workflows/ci.yml"><img src="https://github.com/NoCrypt/hnd-oss/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/NoCrypt/hnd-oss/releases/latest"><img src="https://img.shields.io/github/v/release/NoCrypt/hnd-oss" alt="Latest release"></a>
</p>

Android viewer, snapshot, and recorder app for NE3 / HNDEC WiFi otoscope cameras (`hndec-xxxx`).

## Features

- Circular camera preview with auto-rotate, mirror, and 1x–3x zoom
- Snapshots to `Pictures/HNDEC Scope/` and H.264/MP4 recordings to `Movies/HNDEC Scope/`
- Material 3 Expressive UI with Monet dynamic colors and light/dark theme switcher
- Animated loading preview with camera-disconnect handling and WiFi settings shortcut

## Build

Download the latest signed APK from [Releases](https://github.com/NoCrypt/hnd-oss/releases).

Requires Java 17, Android SDK 37.2, and build-tools 37.0.0.

```bash
./gradlew assembleDebug
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Release signing uses the local, gitignored `keystore.properties` and `keystore/hnd-release.jks`
(see `keystore.properties.example`). Without them, the release build is unsigned.

## Usage

Connect the phone to the camera WiFi (`hndec-xxxx`), then open **HND-OSS**. The app finds the
camera on `192.168.169.x`. Use the bottom controls for Rotate, Mirror, Zoom, Snapshot, and
Record/Stop.

## Credits

Thanks to [haxko/NE3-Scope](https://github.com/haxko/NE3-Scope) for reverse engineering the
NE3/HNDEC otoscope protocol and publishing the reference client. The camera protocol and JPEG
reconstruction here are ported from that work.

---

Application ID `dev.nocrypt.hndoss` · Author NoCrypt
