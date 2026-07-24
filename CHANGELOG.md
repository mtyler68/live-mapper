# Changelog

All notable changes to Live Mapper are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.2.0-DEV] - 2026-07-23

### Added
- Perspective Editor: Display the image dimensions in the status bar for the Perspective Editor
- Transform Editor: Add media output text field and browse button.
- Transform Editor: The media output path defaults to the last output path or the same path as the input media file if no last output path exists. 
- Transform Editor: The media output filename defaults to the input filename with "_transformed" appended. 
- Transform Editor: The transformer log output includes the media image dimensions.

### Changed
- Perspective Editor: frame toolbar buttons use icons (consistent with Mask Editor)
- App version set to 1.2.0-DEV 

## [1.1.0] - 2026-07-22

### Added
- Mask Editor: close an in-progress polygon by clicking its starting vertex handle
- Mask Editor: right-click vertex/edge context menu item **Delete Polygon**
- Persist window position and size across restarts for launcher, editors, and mask preview
- Perspective Editor: Undo / Redo (toolbar + keyboard shortcuts)
- Mask Editor: **Keep Inside** / **Remove Inside** polygon modes (Remove applied after Keep)
- Mask Editor: **Generate Mask Image…** (black/white mask, same dimensions as the image)
- Mask Editor: Undo / Redo, mask preview window, aspect-locked pixel resize
- Mask Editor: right-click while drawing removes the last point; vertex delete and edge insert menus
- Launcher with three editor windows
- **Mask Editor** — polygon masks, save/load `.mask`, apply transparent image export
- **Media Transform Editor** — apply CSV perspective matrix to images/video using the image-transformer engine; output `*_transformed.*`
- Perspective Editor: load matrix CSV; view-only zoom/pan; save matrix to file
- Native packaging scripts (macOS / Windows) and Maven Wrapper
- Live fullscreen preview updates; fullscreen uses absolute destination coordinates (no fit/center/`warpToBounds`)

### Changed
- App version set to 1.1.0
- Matrix clipboard/file order is row-major: `M00,M01,M02,M10,M11,M12,M20,M21,M22`
- Perspective editor view no longer recenters when handles are dragged toward the edge

## [1.0.0] - 2026-07-17

### Added
- Initial Java Swing perspective transform desktop app
- Open image, four corner handles, live 3×3 homography matrix display
- Copy matrix to clipboard (CSV)
- Fullscreen preview on a selected attached display
- Maven project with runnable JAR
