# AGENTS.md

## Project facts

- Single-module Android app (`:app`), Kotlin + Jetpack Compose Material 3 Expressive.
- Package/namespace/applicationId: `dev.nocrypt.hndoss`; app label: `HND-OSS`.
- AGP `9.5.3` uses built-in Kotlin; only `org.jetbrains.kotlin.plugin.compose` is applied.
  Do not add `org.jetbrains.kotlin.android`.
- `compileSdk` 37.2, `targetSdk` 34, `minSdk` 24, Java 17, Gradle wrapper `9.9.2`.
- Compose BOM `2026.11.01` (Material3 `1.5.0`, provides `MaterialExpressiveTheme`).

## Commands

- Debug build: `./gradlew assembleDebug`
- Minified/signed release: `./gradlew assembleRelease`
- Release APK: `app/build/outputs/apk/release/app-release.apk`
- No test suite/lint CI is configured; verify changes by building and, when available,
  installing with `adb install -r app/build/outputs/apk/release/app-release.apk`.

## Signing

- Release signing loads `keystore.properties` + `keystore/hnd-release.jks` from repo root.
- Both files are gitignored; never commit them. `keystore.properties.example` documents keys.
- Without `keystore.properties`, release builds minified but unsigned.

## Architecture

- `MainActivity.kt`: owns `HndUiState`, WiFi network discovery (`192.168.169.x`), theme
  preference (`hnd_prefs` / `dark_mode`), snapshot/recording actions, and disconnect handling.
- `Ne3Client.kt`: UDP protocol to camera `192.168.169.1` (ports 8800/1234), JPEG reconstruction
  (`Ne3Jpeg`), runs on a worker thread and calls back into `MainActivity`.
- `HndScreen.kt`: stateless Compose UI; status/`● REC` text sits under the circular preview and
  opens WiFi settings when tapped. Rotate is an auto-rotate toggle; labels stay short.
- `FrameRenderer.kt`: single fixed-scale square renderer shared by preview, snapshot, and
  recorder. Scale must depend only on source dimensions/zoom/viewport, never rotation angle
  (prevents 45° zoom wobble). Keep transform order in sync with `CameraCircle`.
- `VideoRecorder.kt`: MediaCodec H.264 (512×512, 15 fps) + MediaMuxer MP4. Critical: for
  flexible YUV `Image` input, `queueInputBuffer` must pass `width * height * 3 / 2`, not `0`
  (size `0` silently produces an invalid empty MP4). Supports flexible/semiplanar/planar input.
- `MediaSaver.kt`: MediaStore on Android 10+ (`Pictures/HNDEC Scope`, `Movies/HNDEC Scope`);
  app-specific storage below Q. No storage permissions required.
- `ui/theme/Theme.kt`: Monet dynamic light/dark color schemes via `dynamicLightColorScheme` /
  `dynamicDarkColorScheme` (fallbacks below API 31), wrapped in `MaterialExpressiveTheme`.
  Avoid hardcoded accent colors; use `MaterialTheme.colorScheme`.

## Release

- Version is `versionName` in `app/build.gradle.kts` (SemVer `MAJOR.MINOR.PATCH`) and must
  match the annotated `vX.Y.Z` tag.
- Add a dated `## [X.Y.Z] - YYYY-MM-DD` section to `CHANGELOG.md` (Keep a Changelog) first.
- Pushing a `v*.*.*` tag triggers `.github/workflows/release.yml`, which checks the tag/version,
  builds with repo `KEYSTORE_*` secrets, verifies the APK signature, and publishes a GitHub
  Release with APK + SHA-256 using the changelog section as notes.

## Gotchas

- Camera disconnect/timeout must clear `frame`, set connection `DISCONNECTED`, and finalize
  any active recording; never leave the last frame frozen.
- `autoRotate` gates rotation in preview, snapshot, and recording alike
  (`if (autoRotate) angle + 90° else 0°`).
- Keep `README.md` in sync when package/build/usage details change.
