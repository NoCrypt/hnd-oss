# HND-OSS

Android app for viewing, snapshotting, and recording from NE3 / HNDEC WiFi otoscope cameras
(`hndec-xxxx`).

## Features

- Circular camera preview with rotation, auto-rotate toggle, mirror, and 1x/2x/3x zoom
- Snapshot capture to `Pictures/HNDEC Scope/`
- Video recording (H.264/MP4) to `Movies/HNDEC Scope/`
- Material 3 Expressive Compose UI with Android Monet dynamic colors
- Light/dark theme switcher with persisted preference
- Handles camera disconnects and provides a quick shortcut to WiFi settings

## Requirements

- Android 7.0+ (API 24)
- Java 17
- Android SDK with platform 37.2 and build-tools 37.0.0

## Build

```bash
./gradlew assembleDebug
./gradlew assembleRelease
```

The release APK is written to:

```
app/build/outputs/apk/release/app-release.apk
```

Release signing reads `keystore.properties` from the project root:

```properties
storeFile=keystore/hnd-release.jks
storePassword=...
keyAlias=hnd
keyPassword=...
```

If `keystore.properties` is absent, the release build is produced unsigned/minified without
the release signing config.

## Usage

1. Connect the phone to the camera's WiFi (`hndec-xxxx`) in system settings.
2. Open **HND-OSS**; the app finds the camera on `192.168.169.x`.
3. Use the bottom controls for Rotate (auto-rotate toggle), Mirror, Zoom, Snapshot, and
   Record/Stop.

## Package

- Application ID: `dev.nocrypt.hndoss`
- Author: NoCrypt
