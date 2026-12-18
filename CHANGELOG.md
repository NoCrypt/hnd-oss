# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.1.1] - 2026-12-18

### Changed

- Reduced adaptive icon foreground logo size.

### Fixed

- Prevented white launch flash when the app is set to dark mode.

## [0.1.0] - 2026-12-18

### Added

- Initial public release of HND-OSS.
- Circular camera preview with auto-rotate, mirror, and 1x–3x zoom.
- Snapshot capture to `Pictures/HNDEC Scope/` and H.264/MP4 recording to `Movies/HNDEC Scope/`.
- Material 3 Expressive Compose UI with Monet dynamic colors and persisted light/dark theme.
- Morphing Circle/Sunny/Cookie/Clover camera loading animation.
- Camera disconnect handling, WiFi settings shortcut, and About dialog.
- Adaptive launcher icon with blueprint-style gradient background.
- GitHub Actions CI and tag-based release workflow.

### Changed

- Renamed app to HND-OSS and package ID to `dev.nocrypt.hndoss`.
- Tuned loading animation rotation and morph timing.
- Simplified README and added project credits.

### Fixed

- Fixed recording producing an invalid empty MP4 by queuing flexible YUV buffers with the correct size.
- Fixed stale frame remaining visible after camera disconnect.
- Replaced static rotate offset cycling with an auto-rotate toggle.
